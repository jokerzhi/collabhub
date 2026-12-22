package com.collabhub;

import com.collabhub.platform.mail.MailGateway;
import com.collabhub.platform.mail.MailMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * FR-AUTH-007 密码重置的真实 HTTP、MySQL、Redis 和邮件契约测试。
 *
 * @date 2026-12-22 12:20
 */
@Testcontainers
@Import(PasswordResetIT.MailConfiguration.class)
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PasswordResetIT {

    private static final String REQUEST = "/api/v1/identity/password-reset/requests";
    private static final String CONFIRM = "/api/v1/identity/password-reset/confirm";
    private static final Pattern TOKEN = Pattern.compile("[?&]token=([A-Za-z0-9_-]{43})");
    private static final List<MailMessage> MAIL = new ArrayList<>();

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.35")
            .withDatabaseName("collabhub").withUsername("collabhub").withPassword("collabhub_dev_pwd");
    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void overrideInfrastructure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", REDIS::getFirstMappedPort);
    }

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clearMail() {
        MAIL.clear();
    }

    @Test
    void resetUpdatesPasswordRevokesAllSessionsAndRejectsReplay() {
        User user = activeUser("reset");
        Session first = login(user.email, "OldPass1");
        Session second = login(user.email, "OldPass1");

        ResponseEntity<Map> requested = request(REQUEST, HttpMethod.POST, null, Map.of("email", user.email));
        assertThat(requested.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        String raw = rawToken(latestResetMail(user.email).text());
        String storedHash = jdbc.queryForObject("""
                SELECT token_hash FROM password_reset pr JOIN user_account u ON u.id = pr.user_id
                WHERE u.email = ? ORDER BY pr.id DESC LIMIT 1
                """, String.class, user.email);
        assertThat(storedHash).isEqualTo(sha256(raw)).isNotEqualTo(raw);

        ResponseEntity<Map> confirmed = request(CONFIRM, HttpMethod.POST, null,
                Map.of("token", raw, "newPassword", "NewPass2"));
        assertThat(confirmed.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(me(first.accessToken).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(me(second.accessToken).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refresh(first.refreshToken).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refresh(second.refreshToken).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(loginResponse(user.email, "OldPass1").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(loginResponse(user.email, "NewPass2").getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<Map> replay = request(CONFIRM, HttpMethod.POST, null,
                Map.of("token", raw, "newPassword", "OtherPass3"));
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.GONE);
        assertThat(replay.getBody().get("code")).isEqualTo("PASSWORD_RESET_TOKEN_INVALID");
    }

    @Test
    void unknownAndPendingAccountsReturnIdenticalAcceptedResponseWithoutResetRows() {
        User pending = register("pending-reset");
        String unknown = "unknown-" + UUID.randomUUID() + "@example.com";

        ResponseEntity<Map> unknownResponse = request(REQUEST, HttpMethod.POST, null, Map.of("email", unknown));
        ResponseEntity<Map> pendingResponse = request(REQUEST, HttpMethod.POST, null, Map.of("email", pending.email));

        assertThat(unknownResponse.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(pendingResponse.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(unknownResponse.getBody()).isEqualTo(pendingResponse.getBody());
        assertThat(MAIL.stream().filter(item -> item.subject().equals("CollabHub 密码重置")).count()).isZero();
        Long rows = jdbc.queryForObject("SELECT COUNT(*) FROM password_reset WHERE user_id = ?",
                Long.class, pending.id);
        assertThat(rows).isZero();
    }

    @Test
    void resendInvalidatesOldTokenAndExpiredTokenReturns410() {
        User user = activeUser("expiry");
        request(REQUEST, HttpMethod.POST, null, Map.of("email", user.email));
        String oldToken = rawToken(latestResetMail(user.email).text());
        request(REQUEST, HttpMethod.POST, null, Map.of("email", user.email));
        String newToken = rawToken(latestResetMail(user.email).text());

        ResponseEntity<Map> old = request(CONFIRM, HttpMethod.POST, null,
                Map.of("token", oldToken, "newPassword", "NewPass2"));
        assertThat(old.getStatusCode()).isEqualTo(HttpStatus.GONE);
        jdbc.update("""
                UPDATE password_reset pr JOIN user_account u ON u.id = pr.user_id
                SET pr.expires_at = ? WHERE u.email = ?
                """, LocalDateTime.ofInstant(java.time.Instant.now().minusSeconds(5), ZoneOffset.UTC), user.email);
        ResponseEntity<Map> expired = request(CONFIRM, HttpMethod.POST, null,
                Map.of("token", newToken, "newPassword", "NewPass2"));
        assertThat(expired.getStatusCode()).isEqualTo(HttpStatus.GONE);
        assertThat(expired.getBody().get("code")).isEqualTo("PASSWORD_RESET_TOKEN_INVALID");
    }

    private User activeUser(String prefix) {
        User user = register(prefix);
        jdbc.update("UPDATE user_account SET status = 'ACTIVE', email_verified_at = ? WHERE id = ?",
                LocalDateTime.ofInstant(java.time.Instant.now(), ZoneOffset.UTC), user.id);
        return user;
    }

    private User register(String prefix) {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<Map> response = request("/api/v1/identity/users", HttpMethod.POST, null,
                Map.of("email", email, "displayName", "重置测试", "password", "OldPass1"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return new User(((Number) response.getBody().get("id")).longValue(), email);
    }

    private Session login(String email, String password) {
        ResponseEntity<Map> response = loginResponse(email, password);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return new Session(String.valueOf(response.getBody().get("accessToken")),
                String.valueOf(response.getBody().get("refreshToken")));
    }

    private ResponseEntity<Map> loginResponse(String email, String password) {
        return request("/api/v1/identity/sessions", HttpMethod.POST, null,
                Map.of("email", email, "password", password));
    }

    private ResponseEntity<Map> me(String accessToken) {
        return request("/api/v1/identity/users/me", HttpMethod.GET, accessToken, null);
    }

    private ResponseEntity<Map> refresh(String refreshToken) {
        return request("/api/v1/identity/sessions/refresh", HttpMethod.POST, null,
                Map.of("refreshToken", refreshToken));
    }

    private MailMessage latestResetMail(String email) {
        return MAIL.stream().filter(item -> item.to().equals(email) && item.subject().equals("CollabHub 密码重置"))
                .reduce((first, second) -> second).orElseThrow();
    }

    private static String rawToken(String text) {
        Matcher matcher = TOKEN.matcher(text);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static String sha256(String raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private ResponseEntity<Map> request(String path, HttpMethod method, String accessToken, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (accessToken != null) headers.setBearerAuth(accessToken);
        return rest.exchange(path, method, new HttpEntity<>(body, headers), Map.class);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class MailConfiguration {
        @Bean
        @Primary
        MailGateway capturingMailGateway() {
            return MAIL::add;
        }
    }

    private record User(long id, String email) {
    }

    private record Session(String accessToken, String refreshToken) {
    }
}
