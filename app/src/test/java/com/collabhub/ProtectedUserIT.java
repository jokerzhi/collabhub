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
 * M2-4 受保护接口的端到端认证测试。
 *
 * <p>覆盖完整 HTTP 与 Spring Security 过滤器链，而不是只调用 Controller 方法：
 * 有效 access token 能读取当前用户，缺失或无效令牌都返回统一 RFC 9457 错误。
 *
 * @date 2026-12-18 15:23
 */
@Testcontainers
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProtectedUserIT {

    private static final String REGISTER = "/api/v1/identity/users";
    private static final String LOGIN = "/api/v1/identity/sessions";
    private static final String CURRENT_USER = "/api/v1/identity/users/me";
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

    @Test
    void returnsCurrentUserWithValidAccessToken() {
        String email = "protected-" + UUID.randomUUID() + "@example.com";
        register(email);
        String accessToken = accessToken(login(email));

        ResponseEntity<Map> response = getCurrentUser("Bearer " + accessToken);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> body = asMap(response.getBody());
        assertThat(body.get("email")).isEqualTo(email);
        assertThat(body.get("displayName")).isEqualTo("受保护用户");
        assertThat(body.get("id")).isNotNull();
        assertThat(body.keySet()).doesNotContain("password", "passwordHash");
    }

    @Test
    void rejectsRequestWithoutAccessToken() {
        ResponseEntity<Map> response = rest.getForEntity(CURRENT_USER, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("AUTHENTICATION_REQUIRED");
    }

    @Test
    void rejectsInvalidAccessToken() {
        ResponseEntity<Map> response = getCurrentUser("Bearer invalid-token");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("INVALID_ACCESS_TOKEN");
    }

    private void register(String email) {
        ResponseEntity<Map> response = rest.postForEntity(REGISTER,
                Map.of("email", email, "displayName", "受保护用户", "password", PASSWORD), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    private ResponseEntity<Map> login(String email) {
        ResponseEntity<Map> response = rest.postForEntity(LOGIN,
                Map.of("email", email, "password", PASSWORD), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response;
    }

    private static String accessToken(ResponseEntity<Map> login) {
        return String.valueOf(asMap(login.getBody()).get("accessToken"));
    }

    private ResponseEntity<Map> getCurrentUser(String authorization) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, authorization);
        return rest.exchange(CURRENT_USER, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
