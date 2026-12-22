package com.collabhub;

import com.collabhub.platform.identity.IdentityPort;
import com.collabhub.platform.mail.MailGateway;
import com.collabhub.platform.mail.MailMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * FR-AUTH-002 的真实 HTTP、Flyway 和 MySQL 集成测试。
 *
 * <p>SMTP 网关用可检查替身代替，以便准确取得随机原始令牌；真实 Mailpit 验收另行执行。
 * 数据库仍使用 Testcontainers MySQL，哈希、状态流转和事务均运行真实实现。
 *
 * @date 2026-12-22 08:13
 */
@Testcontainers
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EmailVerificationIT {

    private static final String REGISTER = "/api/v1/identity/users";
    private static final String CONFIRM = "/api/v1/identity/email-verification/confirm";
    private static final String RESEND = "/api/v1/identity/email-verification/resend";
    private static final String PASSWORD = "Passw0rd!";
    private static final Pattern TOKEN = Pattern.compile("[?&]token=([A-Za-z0-9_-]{43})");

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.35")
            .withDatabaseName("collabhub")
            .withUsername("collabhub")
            .withPassword("collabhub_dev_pwd");

    @DynamicPropertySource
    static void overrideDatasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
    }

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private IdentityPort identityPort;

    @MockitoBean
    private MailGateway mailGateway;

    @Test
    void registrationStoresOnlyHashAndConfirmActivatesExactlyOnce() {
        String email = uniqueEmail("confirm");
        ResponseEntity<Map> registered = register(email);
        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        MailMessage mail = capturedMail();
        String rawToken = tokenFrom(mail);
        String storedHash = jdbc.queryForObject("""
                SELECT v.token_hash FROM email_verification v
                JOIN user_account a ON a.id = v.user_id WHERE a.email = ?
                """, String.class, email);
        assertThat(storedHash).isEqualTo(sha256(rawToken)).isNotEqualTo(rawToken);
        assertThat(mail.to()).isEqualTo(email);
        assertThat(mail.text()).contains("24").doesNotContain(PASSWORD, "accessToken");

        ResponseEntity<Map> confirmed = confirm(rawToken);
        assertThat(confirmed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(asMap(confirmed.getBody())).containsEntry("status", "ACTIVE")
                .containsKey("emailVerifiedAt");

        long userId = userId(email);
        assertThat(jdbc.queryForObject("SELECT status FROM user_account WHERE id = ?",
                String.class, userId)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT email_verified_at FROM user_account WHERE id = ?",
                Object.class, userId)).isNotNull();
        assertThat(identityPort.isVerified(userId)).isTrue();
        assertThat(identityPort.findVerifiedUserId(email)).isEqualTo(Optional.of(userId));

        ResponseEntity<Map> replay = confirm(rawToken);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.GONE);
        assertThat(asMap(replay.getBody()).get("code")).isEqualTo("EMAIL_VERIFICATION_TOKEN_INVALID");
    }

    @Test
    void resendInvalidatesOldTokenAndAcceptsUnknownEmailWithoutDisclosure() {
        String email = uniqueEmail("resend");
        register(email);
        String oldToken = tokenFrom(capturedMail());
        clearInvocations(mailGateway);

        ResponseEntity<Map> resent = resend(email.toUpperCase());
        assertThat(resent.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(asMap(resent.getBody())).containsExactly(Map.entry("status", "ACCEPTED"));
        String newToken = tokenFrom(capturedMail());
        assertThat(newToken).isNotEqualTo(oldToken);
        assertThat(confirm(oldToken).getStatusCode()).isEqualTo(HttpStatus.GONE);
        assertThat(confirm(newToken).getStatusCode()).isEqualTo(HttpStatus.OK);

        clearInvocations(mailGateway);
        ResponseEntity<Map> unknown = resend(uniqueEmail("unknown"));
        ResponseEntity<Map> verified = resend(email);
        assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(asMap(unknown.getBody())).isEqualTo(asMap(verified.getBody()));
        verifyNoInteractions(mailGateway);
    }

    @Test
    void expiredTokenReturns410AndLeavesUserPending() {
        String email = uniqueEmail("expired");
        register(email);
        String rawToken = tokenFrom(capturedMail());
        jdbc.update("""
                UPDATE email_verification v JOIN user_account a ON a.id = v.user_id
                SET v.expires_at = DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 1 SECOND)
                WHERE a.email = ?
                """, email);

        ResponseEntity<Map> response = confirm(rawToken);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.GONE);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("EMAIL_VERIFICATION_TOKEN_INVALID");
        assertThat(jdbc.queryForObject("SELECT status FROM user_account WHERE email = ?",
                String.class, email)).isEqualTo("PENDING");
    }

    @Test
    void smtpFailureKeepsRegistrationAndCanBeRetried() {
        String email = uniqueEmail("retry");
        doThrow(new IllegalStateException("SMTP unavailable")).when(mailGateway).send(any());

        ResponseEntity<Map> registered = register(email);

        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(jdbc.queryForObject("""
                SELECT v.delivery_status FROM email_verification v
                JOIN user_account a ON a.id = v.user_id WHERE a.email = ?
                """, String.class, email)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT status FROM user_account WHERE email = ?",
                String.class, email)).isEqualTo("PENDING");

        clearInvocations(mailGateway);
        ResponseEntity<Map> resent = resend(email);
        assertThat(resent.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(confirm(tokenFrom(capturedMail())).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void blankTokenIsRejectedByContractValidation() {
        ResponseEntity<Map> response = rest.postForEntity(CONFIRM, Map.of("token", " "), Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("VALIDATION_FAILED");
    }

    private ResponseEntity<Map> register(String email) {
        return rest.postForEntity(REGISTER,
                Map.of("email", email, "displayName", "Verify User", "password", PASSWORD), Map.class);
    }

    private ResponseEntity<Map> confirm(String token) {
        return rest.postForEntity(CONFIRM, Map.of("token", token), Map.class);
    }

    private ResponseEntity<Map> resend(String email) {
        return rest.postForEntity(RESEND, Map.of("email", email), Map.class);
    }

    private MailMessage capturedMail() {
        ArgumentCaptor<MailMessage> captor = ArgumentCaptor.forClass(MailMessage.class);
        verify(mailGateway).send(captor.capture());
        return captor.getValue();
    }

    private static String tokenFrom(MailMessage mail) {
        Matcher matcher = TOKEN.matcher(mail.text());
        assertThat(matcher.find()).as("邮件必须含 Base64URL 验证令牌").isTrue();
        return matcher.group(1);
    }

    private long userId(String email) {
        Long id = jdbc.queryForObject("SELECT id FROM user_account WHERE email = ?", Long.class, email);
        assertThat(id).isNotNull();
        return id;
    }

    private static String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }

    private static String sha256(String raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
