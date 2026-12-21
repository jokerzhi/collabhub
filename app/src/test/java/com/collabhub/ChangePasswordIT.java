package com.collabhub;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * FR-AUTH-006 修改密码的真实 HTTP 与 MySQL 集成测试。
 *
 * <p>同一账号建立两个会话，验证改密后当前会话仍可用、其他会话的双令牌立即失效，
 * 以及新旧密码的登录结果，覆盖控制器、安全过滤器、事务和数据库。
 *
 * @date 2026-12-21 13:36
 */
@Testcontainers
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChangePasswordIT {

    private static final String REGISTER = "/api/v1/identity/users";
    private static final String LOGIN = "/api/v1/identity/sessions";
    private static final String REFRESH = "/api/v1/identity/sessions/refresh";
    private static final String CURRENT_USER = "/api/v1/identity/users/me";
    private static final String CHANGE_PASSWORD = "/api/v1/identity/users/me/password";
    private static final String OLD_PASSWORD = "Passw0rd!";
    private static final String NEW_PASSWORD = "NewPassw0rd!";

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

    @Test
    void keepsCurrentSessionAndRevokesOtherSessionsAfterPasswordChange() {
        String email = "password-" + UUID.randomUUID() + "@example.com";
        register(email);
        Map<String, Object> current = asMap(login(email, OLD_PASSWORD).getBody());
        Map<String, Object> other = asMap(login(email, OLD_PASSWORD).getBody());

        ResponseEntity<Void> changed = changePassword(accessToken(current), OLD_PASSWORD, NEW_PASSWORD);
        assertThat(changed.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(currentUser(accessToken(current)).getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<Map> otherAccess = currentUser(accessToken(other));
        assertThat(otherAccess.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(asMap(otherAccess.getBody()).get("code")).isEqualTo("INVALID_ACCESS_TOKEN");

        ResponseEntity<Map> otherRefresh = refresh(refreshToken(other));
        assertThat(otherRefresh.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(asMap(otherRefresh.getBody()).get("code")).isEqualTo("INVALID_REFRESH_TOKEN");

        assertThat(login(email, OLD_PASSWORD).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(login(email, NEW_PASSWORD).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void rejectsIncorrectCurrentPasswordAndKeepsExistingCredentialsValid() {
        String email = "password-" + UUID.randomUUID() + "@example.com";
        register(email);
        Map<String, Object> login = asMap(login(email, OLD_PASSWORD).getBody());

        ResponseEntity<Map> response = rest.exchange(CHANGE_PASSWORD, HttpMethod.POST,
                new HttpEntity<>(Map.of("currentPassword", "WrongPass1!", "newPassword", NEW_PASSWORD),
                        bearer(accessToken(login))), Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("INVALID_CURRENT_PASSWORD");
        assertThat(currentUser(accessToken(login)).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(login(email, OLD_PASSWORD).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private void register(String email) {
        ResponseEntity<Map> response = rest.postForEntity(REGISTER,
                Map.of("email", email, "displayName", "改密用户", "password", OLD_PASSWORD), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    private ResponseEntity<Map> login(String email, String password) {
        return rest.postForEntity(LOGIN, Map.of("email", email, "password", password), Map.class);
    }

    private ResponseEntity<Void> changePassword(String accessToken, String currentPassword, String newPassword) {
        return rest.exchange(CHANGE_PASSWORD, HttpMethod.POST,
                new HttpEntity<>(Map.of("currentPassword", currentPassword, "newPassword", newPassword),
                        bearer(accessToken)), Void.class);
    }

    private ResponseEntity<Map> currentUser(String accessToken) {
        return rest.exchange(CURRENT_USER, HttpMethod.GET,
                new HttpEntity<>(bearer(accessToken)), Map.class);
    }

    private ResponseEntity<Map> refresh(String refreshToken) {
        return rest.postForEntity(REFRESH, Map.of("refreshToken", refreshToken), Map.class);
    }

    private static HttpHeaders bearer(String accessToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(accessToken);
        return headers;
    }

    private static String accessToken(Map<String, Object> body) {
        return String.valueOf(body.get("accessToken"));
    }

    private static String refreshToken(Map<String, Object> body) {
        return String.valueOf(body.get("refreshToken"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
