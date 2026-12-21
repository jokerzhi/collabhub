package com.collabhub;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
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

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * FR-WS-001 创建工作空间的端到端测试。
 *
 * <p>契约：POST /api/v1/workspaces 只接收 name；成功返回 201 和自动生成的 slug，
 * 创建者在 workspace_member 中必须是 OWNER。匿名请求 401，非法名称 400。
 *
 * @date 2026-12-18 15:23
 */
@Testcontainers
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CreateWorkspaceIT {

    private static final String REGISTER = "/api/v1/identity/users";
    private static final String LOGIN = "/api/v1/identity/sessions";
    private static final String WORKSPACES = "/api/v1/workspaces";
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
    void createsWorkspaceAndAssignsOwnerRole() {
        String accessToken = registerAndLogin();

        ResponseEntity<Map> response = createWorkspace(accessToken, "我的协作空间");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getLocation()).isNotNull();
        Map<String, Object> body = asMap(response.getBody());
        assertThat(body.get("id")).isNotNull();
        assertThat(body.get("name")).isEqualTo("我的协作空间");
        assertThat(String.valueOf(body.get("slug"))).matches("workspace-[0-9a-f]{12}");
        assertThat(body.get("status")).isEqualTo("ACTIVE");
        assertThat(body.get("role")).isEqualTo("OWNER");

        String role = jdbc.queryForObject("""
                SELECT m.role
                FROM workspace_member m
                JOIN workspace w ON w.id = m.workspace_id
                WHERE w.slug = ?
                """, String.class, body.get("slug"));
        assertThat(role).isEqualTo("OWNER");
    }

    @Test
    void rejectsAnonymousWorkspaceCreation() {
        ResponseEntity<Map> response = createWorkspace(null, "未登录空间");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("AUTHENTICATION_REQUIRED");
    }

    @Test
    void rejectsNameShorterThanTwoCharacters() {
        String accessToken = registerAndLogin();

        ResponseEntity<Map> response = createWorkspace(accessToken, "短");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        Map<String, Object> body = asMap(response.getBody());
        assertThat(body.get("code")).isEqualTo("VALIDATION_FAILED");
        assertThat(asMap(body.get("errors"))).containsKey("name");
    }

    private ResponseEntity<Map> createWorkspace(String accessToken, String name) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (accessToken != null) {
            headers.setBearerAuth(accessToken);
        }
        return rest.exchange(WORKSPACES, HttpMethod.POST,
                new HttpEntity<>(Map.of("name", name), headers), Map.class);
    }

    private String registerAndLogin() {
        String email = "workspace-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<Map> registered = rest.postForEntity(REGISTER,
                Map.of("email", email, "displayName", "空间所有者", "password", PASSWORD), Map.class);
        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<Map> login = rest.postForEntity(LOGIN,
                Map.of("email", email, "password", PASSWORD), Map.class);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        return String.valueOf(asMap(login.getBody()).get("accessToken"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
