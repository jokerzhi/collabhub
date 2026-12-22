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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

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
 * M2-14 空间邀请与成员管理的真实 HTTP、Flyway、MySQL 集成测试。
 * 邮件使用可检查网关取得随机令牌；真实 Mailpit 验收在批次收尾另行执行。
 *
 * @date 2026-12-22 11:15
 */
@Testcontainers
@Import(WorkspaceInvitationIT.MailConfiguration.class)
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WorkspaceInvitationIT {

    private static final String REGISTER = "/api/v1/identity/users";
    private static final String LOGIN = "/api/v1/identity/sessions";
    private static final String VERIFY = "/api/v1/identity/email-verification/confirm";
    private static final String WORKSPACES = "/api/v1/workspaces";
    private static final String INVITATIONS = WORKSPACES + "/invitations";
    private static final String ACCEPT = INVITATIONS + "/accept";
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

    private static final List<MailMessage> sentMail = new ArrayList<>();

    @BeforeEach
    void captureMail() {
        sentMail.clear();
    }

    /** 显式导入内存网关，避免 Mockito 自附加限制，并保证能读取事务提交后的随机令牌。 */
    @TestConfiguration(proxyBeanMethods = false)
    static class MailConfiguration {
        @Bean
        @Primary
        MailGateway capturingMailGateway() {
            return sentMail::add;
        }
    }

    @Test
    void verifiedOwnerInvitesUnregisteredUserWhoVerifiesAcceptsAndSwitchesWorkspace() {
        User owner = verifiedUser("owner");
        long workspaceId = createWorkspace(owner, "双人协作空间");
        String invitedEmail = uniqueEmail("invited");

        ResponseEntity<Map> invited = invite(owner, workspaceId, invitedEmail, "MEMBER");
        assertThat(invited.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Map<String, Object> invitation = asMap(invited.getBody());
        assertThat(invitation.get("email")).isEqualTo(invitedEmail);
        assertThat(invitation.get("status")).isEqualTo("PENDING");
        String invitationToken = rawToken(mailTo(invitedEmail, "CollabHub 空间邀请").text());
        assertThat(invitation.toString()).doesNotContain(invitationToken);

        User recipient = verifiedUser(invitedEmail, "受邀用户");
        ResponseEntity<Map> accepted = accept(recipient, invitationToken);
        assertThat(accepted.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(asMap(accepted.getBody()).get("role")).isEqualTo("MEMBER");
        assertThat(((Number) asMap(accepted.getBody()).get("workspaceId")).longValue()).isEqualTo(workspaceId);

        ResponseEntity<Map> current = request(WORKSPACES + "/current", HttpMethod.GET, recipient.accessToken,
                workspaceId, null);
        assertThat(current.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(asMap(current.getBody()).get("role")).isEqualTo("MEMBER");

        Map<String, Object> stored = jdbc.queryForMap(
                "SELECT token_hash, accepted_at FROM workspace_invitation WHERE id = ?", invitation.get("id"));
        assertThat(stored.get("token_hash")).isEqualTo(sha256(invitationToken));
        assertThat(stored.get("accepted_at")).isNotNull();
    }

    @Test
    void duplicateInvitationDoesNotSendAgainAndPendingInviterIsRejected() {
        User owner = verifiedUser("owner");
        long workspaceId = createWorkspace(owner, "重复邀请空间");
        String email = uniqueEmail("new");

        ResponseEntity<Map> first = invite(owner, workspaceId, email, "GUEST");
        int invitationMailCount = invitationMailCount(email);
        ResponseEntity<Map> duplicate = invite(owner, workspaceId, email.toUpperCase(), "MEMBER");

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(asMap(duplicate.getBody()).get("id")).isEqualTo(asMap(first.getBody()).get("id"));
        assertThat(asMap(duplicate.getBody()).get("role")).isEqualTo("GUEST");
        assertThat(invitationMailCount(email)).isEqualTo(invitationMailCount);
        Long rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM workspace_invitation WHERE workspace_id = ? AND email = ?",
                Long.class, workspaceId, email);
        assertThat(rows).isEqualTo(1L);

        User pending = registerUser(uniqueEmail("pending"), "未验证邀请者");
        pending = login(pending);
        long pendingWorkspace = createWorkspace(pending, "未验证用户空间");
        ResponseEntity<Map> rejected = invite(pending, pendingWorkspace, uniqueEmail("other"), "MEMBER");
        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(asMap(rejected.getBody()).get("code")).isEqualTo("EMAIL_VERIFICATION_REQUIRED");
    }

    @Test
    void expiredAndConsumedInvitationsReturn410() {
        User owner = verifiedUser("owner");
        long workspaceId = createWorkspace(owner, "令牌边界空间");
        String expiredEmail = uniqueEmail("expired");
        long expiredId = invitationId(invite(owner, workspaceId, expiredEmail, "MEMBER"));
        String expiredToken = rawToken(mailTo(expiredEmail, "CollabHub 空间邀请").text());
        User expiredUser = verifiedUser(expiredEmail, "过期令牌用户");
        jdbc.update("UPDATE workspace_invitation SET expires_at = ? WHERE id = ?",
                LocalDateTime.ofInstant(java.time.Instant.now().minusSeconds(60), ZoneOffset.UTC), expiredId);

        ResponseEntity<Map> expired = accept(expiredUser, expiredToken);
        assertThat(expired.getStatusCode()).isEqualTo(HttpStatus.GONE);
        assertThat(asMap(expired.getBody()).get("code")).isEqualTo("WORKSPACE_INVITATION_INVALID");

        String consumedEmail = uniqueEmail("consumed");
        invite(owner, workspaceId, consumedEmail, "MEMBER");
        String consumedToken = rawToken(mailTo(consumedEmail, "CollabHub 空间邀请").text());
        User consumedUser = verifiedUser(consumedEmail, "一次性令牌用户");
        assertThat(accept(consumedUser, consumedToken).getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<Map> replay = accept(consumedUser, consumedToken);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.GONE);
        assertThat(asMap(replay.getBody()).get("code")).isEqualTo("WORKSPACE_INVITATION_INVALID");
    }

    @Test
    void adminManagesMembersAndOwnershipTransferLeavesExactlyOneOwner() {
        User owner = verifiedUser("owner");
        long workspaceId = createWorkspace(owner, "成员管理空间");
        User member = invitedMember(owner, workspaceId, "member");

        ResponseEntity<Map> memberTriesManage = request(
                WORKSPACES + "/members/" + owner.id, HttpMethod.PATCH, member.accessToken, workspaceId,
                Map.of("role", "MEMBER"));
        assertThat(memberTriesManage.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(asMap(memberTriesManage.getBody()).get("code")).isEqualTo("WORKSPACE_MEMBER_MANAGEMENT_FORBIDDEN");

        ResponseEntity<Map> promoted = request(WORKSPACES + "/members/" + member.id, HttpMethod.PATCH,
                owner.accessToken, workspaceId, Map.of("role", "ADMIN"));
        assertThat(promoted.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(asMap(promoted.getBody()).get("role")).isEqualTo("ADMIN");
        assertThat(invite(member, workspaceId, uniqueEmail("third"), "MEMBER").getStatusCode())
                .isEqualTo(HttpStatus.CREATED);

        ResponseEntity<Map> transferred = request(WORKSPACES + "/ownership", HttpMethod.POST,
                owner.accessToken, workspaceId, Map.of("newOwnerId", member.id));
        assertThat(transferred.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(asMap(transferred.getBody()).get("role")).isEqualTo("ADMIN");
        List<String> owners = jdbc.queryForList("""
                SELECT role FROM workspace_member
                WHERE workspace_id = ? AND role = 'OWNER' AND deleted_at IS NULL
                """, String.class, workspaceId);
        assertThat(owners).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT role FROM workspace_member WHERE workspace_id = ? AND user_id = ?",
                String.class, workspaceId, member.id)).isEqualTo("OWNER");
        assertThat(jdbc.queryForObject("SELECT role FROM workspace_member WHERE workspace_id = ? AND user_id = ?",
                String.class, workspaceId, owner.id)).isEqualTo("ADMIN");

        ResponseEntity<Map> removeOwner = request(WORKSPACES + "/members/" + member.id, HttpMethod.DELETE,
                owner.accessToken, workspaceId, null);
        assertThat(removeOwner.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(asMap(removeOwner.getBody()).get("code")).isEqualTo("WORKSPACE_OWNER_REMOVAL_FORBIDDEN");
    }

    @Test
    void removedMemberAcceptsNewInvitationAndRestoresTheSameRow() {
        User owner = verifiedUser("owner");
        long workspaceId = createWorkspace(owner, "成员恢复空间");
        User member = invitedMember(owner, workspaceId, "restore");
        Map<String, Object> before = jdbc.queryForMap(
                "SELECT id, created_at FROM workspace_member WHERE workspace_id = ? AND user_id = ?",
                workspaceId, member.id);

        ResponseEntity<Map> removed = request(WORKSPACES + "/members/" + member.id, HttpMethod.DELETE,
                owner.accessToken, workspaceId, null);
        assertThat(removed.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        ResponseEntity<Map> reinvited = invite(owner, workspaceId, member.email, "MEMBER");
        assertThat(reinvited.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String newToken = rawToken(mailTo(member.email, "CollabHub 空间邀请").text());
        ResponseEntity<Map> restored = accept(member, newToken);

        assertThat(restored.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> after = jdbc.queryForMap(
                "SELECT id, created_at, deleted_at FROM workspace_member WHERE workspace_id = ? AND user_id = ?",
                workspaceId, member.id);
        assertThat(after.get("id")).isEqualTo(before.get("id"));
        assertThat(after.get("created_at")).isEqualTo(before.get("created_at"));
        assertThat(after.get("deleted_at")).isNull();
        Long rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM workspace_member WHERE workspace_id = ? AND user_id = ?",
                Long.class, workspaceId, member.id);
        assertThat(rows).isEqualTo(1L);
    }
    private User invitedMember(User owner, long workspaceId, String prefix) {
        String email = uniqueEmail(prefix);
        invite(owner, workspaceId, email, "MEMBER");
        String token = rawToken(mailTo(email, "CollabHub 空间邀请").text());
        User user = verifiedUser(email, prefix);
        assertThat(accept(user, token).getStatusCode()).isEqualTo(HttpStatus.OK);
        return user;
    }

    private User verifiedUser(String prefix) {
        return verifiedUser(uniqueEmail(prefix), prefix);
    }

    private User verifiedUser(String email, String displayName) {
        User user = registerUser(email, displayName);
        MailMessage verification = mailTo(email, "CollabHub 邮箱验证");
        ResponseEntity<Map> confirmed = request(VERIFY, HttpMethod.POST, null, null,
                Map.of("token", rawToken(verification.text())));
        assertThat(confirmed.getStatusCode()).isEqualTo(HttpStatus.OK);
        return login(user);
    }

    private User registerUser(String email, String displayName) {
        ResponseEntity<Map> response = request(REGISTER, HttpMethod.POST, null, null,
                Map.of("email", email, "displayName", displayName, "password", PASSWORD));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        long id = ((Number) asMap(response.getBody()).get("id")).longValue();
        return new User(id, email, null);
    }

    private User login(User user) {
        ResponseEntity<Map> response = request(LOGIN, HttpMethod.POST, null, null,
                Map.of("email", user.email, "password", PASSWORD));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return new User(user.id, user.email, String.valueOf(asMap(response.getBody()).get("accessToken")));
    }

    private long createWorkspace(User user, String name) {
        ResponseEntity<Map> response = request(WORKSPACES, HttpMethod.POST, user.accessToken, null, Map.of("name", name));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private ResponseEntity<Map> invite(User user, long workspaceId, String email, String role) {
        return request(INVITATIONS, HttpMethod.POST, user.accessToken, workspaceId,
                Map.of("email", email, "role", role));
    }

    private ResponseEntity<Map> accept(User user, String token) {
        return request(ACCEPT, HttpMethod.POST, user.accessToken, null, Map.of("token", token));
    }

    private ResponseEntity<Map> request(String path, HttpMethod method, String accessToken, Long workspaceId, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (accessToken != null) headers.setBearerAuth(accessToken);
        if (workspaceId != null) headers.set("X-Workspace-Id", workspaceId.toString());
        return rest.exchange(path, method, new HttpEntity<>(body, headers), Map.class);
    }

    private long invitationId(ResponseEntity<Map> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private MailMessage mailTo(String email, String subject) {
        return sentMail.stream()
                .filter(item -> item.to().equals(email) && item.subject().equals(subject))
                .reduce((first, second) -> second)
                .orElseThrow(() -> new AssertionError("没有找到邮件: " + email + " / " + subject));
    }

    private int invitationMailCount(String email) {
        return (int) sentMail.stream()
                .filter(item -> item.to().equalsIgnoreCase(email) && item.subject().equals("CollabHub 空间邀请"))
                .count();
    }

    private static String rawToken(String text) {
        Matcher matcher = TOKEN.matcher(text);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static String sha256(String raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }

    private static final class User {
        private final long id;
        private final String email;
        private final String accessToken;

        private User(long id, String email, String accessToken) {
            this.id = id;
            this.email = email;
            this.accessToken = accessToken;
        }
    }
}

