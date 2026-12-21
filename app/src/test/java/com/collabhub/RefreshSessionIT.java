package com.collabhub;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * FR-AUTH-004 刷新令牌轮换与重放检测的端到端测试。
 *
 * <p>每次刷新都产生新的 access/refresh token。旧 refresh token 被再次使用时，
 * 不仅旧会话失效，新会话也必须被吊销，阻止攻击者和合法客户端继续使用。
 *
 * @date 2026-12-18 15:53
 */
@Testcontainers
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RefreshSessionIT {

    private static final String REGISTER = "/api/v1/identity/users";
    private static final String LOGIN = "/api/v1/identity/sessions";
    private static final String REFRESH = "/api/v1/identity/sessions/refresh";
    private static final String PASSWORD = "Passw0rd!";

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

    @Test
    void rotatesRefreshTokenAndLatestTokenRemainsUsable() {
        String original = registerAndLogin();

        ResponseEntity<Map> firstRefresh = refresh(original);
        assertThat(firstRefresh.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> body = asMap(firstRefresh.getBody());
        assertThat(body.get("accessToken")).isNotNull();
        String rotated = String.valueOf(body.get("refreshToken"));
        assertThat(rotated).isNotEqualTo(original);

        ResponseEntity<Map> secondRefresh = refresh(rotated);
        assertThat(secondRefresh.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(asMap(secondRefresh.getBody()).get("accessToken")).isNotNull();
    }

    @Test
    void replayingRotatedTokenRevokesEverySession() {
        String original = registerAndLogin();
        String userId = jdbc.queryForObject("""
                SELECT a.id FROM user_account a
                JOIN user_session s ON s.user_id = a.id
                WHERE s.refresh_token_hash = ?
                """, String.class, com.collabhub.identity.internal.security.RefreshTokenFactory.sha256Hex(original));

        String rotated = String.valueOf(asMap(refresh(original).getBody()).get("refreshToken"));

        ResponseEntity<Map> replay = refresh(original);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(asMap(replay.getBody()).get("code")).isEqualTo("REFRESH_TOKEN_REPLAY_DETECTED");

        ResponseEntity<Map> latest = refresh(rotated);
        assertThat(latest.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(asMap(latest.getBody()).get("code")).isEqualTo("INVALID_REFRESH_TOKEN");

        Integer activeSessions = jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_session WHERE user_id = ? AND revoked_at IS NULL",
                Integer.class, userId);
        assertThat(activeSessions).isZero();
    }

    @Test
    void rejectsUnknownRefreshToken() {
        ResponseEntity<Map> response = refresh("unknown-refresh-token");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("INVALID_REFRESH_TOKEN");
    }

    private String registerAndLogin() {
        String email = "refresh-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<Map> registered = rest.postForEntity(REGISTER,
                Map.of("email", email, "displayName", "刷新用户", "password", PASSWORD), Map.class);
        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<Map> login = rest.postForEntity(LOGIN,
                Map.of("email", email, "password", PASSWORD), Map.class);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        return String.valueOf(asMap(login.getBody()).get("refreshToken"));
    }

    private ResponseEntity<Map> refresh(String refreshToken) {
        return rest.postForEntity(REFRESH, Map.of("refreshToken", refreshToken), Map.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
