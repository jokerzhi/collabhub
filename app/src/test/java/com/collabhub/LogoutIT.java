package com.collabhub;

import com.collabhub.identity.internal.security.JwtTokenIssuer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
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

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * FR-AUTH-005 的真实 MySQL、Redis 和 HTTP 登出验收。
 *
 * @date 2026-12-22 12:20
 */
@Testcontainers
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LogoutIT {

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
    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private JwtTokenIssuer tokens;

    @Test
    void currentLogoutRevokesOnlyCurrentSessionAndUsesBoundedRedisTtl() {
        String email = register();
        Session first = login(email);
        Session second = login(email);
        String jti = tokens.verifyAndGetClaims(first.accessToken).jti();

        ResponseEntity<Map> logout = request("/api/v1/identity/sessions/current", HttpMethod.DELETE,
                first.accessToken, null);
        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(me(first.accessToken).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refresh(first.refreshToken).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(me(second.accessToken).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(refresh(second.refreshToken).getStatusCode()).isEqualTo(HttpStatus.OK);

        String key = "identity:access-blacklist:" + jti;
        assertThat(redis.hasKey(key)).isTrue();
        assertThat(redis.getExpire(key)).isBetween(1L, 900L);
        String reason = jdbc.queryForObject("""
                SELECT revoke_reason FROM user_session s
                JOIN user_account u ON u.id = s.user_id
                WHERE u.email = ? AND s.revoke_reason = 'LOGOUT'
                """, String.class, email);
        assertThat(reason).isEqualTo("LOGOUT");
    }

    @Test
    void allDeviceLogoutInvalidatesEveryAccessAndRefreshToken() {
        String email = register();
        Session first = login(email);
        Session second = login(email);

        ResponseEntity<Map> logout = request("/api/v1/identity/sessions", HttpMethod.DELETE,
                first.accessToken, null);
        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(me(first.accessToken).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(me(second.accessToken).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refresh(first.refreshToken).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(refresh(second.refreshToken).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        Long active = jdbc.queryForObject("""
                SELECT COUNT(*) FROM user_session s JOIN user_account u ON u.id = s.user_id
                WHERE u.email = ? AND s.revoked_at IS NULL
                """, Long.class, email);
        assertThat(active).isZero();
    }

    private String register() {
        String email = "logout-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<Map> response = request("/api/v1/identity/users", HttpMethod.POST, null,
                Map.of("email", email, "displayName", "登出测试", "password", "Passw0rd!"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return email;
    }

    private Session login(String email) {
        ResponseEntity<Map> response = request("/api/v1/identity/sessions", HttpMethod.POST, null,
                Map.of("email", email, "password", "Passw0rd!"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return new Session(String.valueOf(response.getBody().get("accessToken")),
                String.valueOf(response.getBody().get("refreshToken")));
    }

    private ResponseEntity<Map> me(String accessToken) {
        return request("/api/v1/identity/users/me", HttpMethod.GET, accessToken, null);
    }

    private ResponseEntity<Map> refresh(String refreshToken) {
        return request("/api/v1/identity/sessions/refresh", HttpMethod.POST, null,
                Map.of("refreshToken", refreshToken));
    }

    private ResponseEntity<Map> request(String path, HttpMethod method, String accessToken, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (accessToken != null) headers.setBearerAuth(accessToken);
        return rest.exchange(path, method, new HttpEntity<>(body, headers), Map.class);
    }

    private record Session(String accessToken, String refreshToken) {
    }
}
