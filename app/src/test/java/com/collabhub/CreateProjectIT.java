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
 * FR-PRJ-001 创建项目的真实 HTTP 与 MySQL 集成测试。
 *
 * <p>覆盖项目落库、空间上下文缺失、跨空间访问、GUEST 权限和颜色格式校验。
 * 请求体不能指定租户，数据库中的 workspace_id 必须来自经成员校验的请求头。
 *
 * @date 2026-12-21 14:23
 */
@Testcontainers
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CreateProjectIT {

    private static final String REGISTER = "/api/v1/identity/users";
    private static final String LOGIN = "/api/v1/identity/sessions";
    private static final String CURRENT_USER = "/api/v1/identity/users/me";
    private static final String WORKSPACES = "/api/v1/workspaces";
    private static final String PROJECTS = "/api/v1/projects";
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
    void createsProjectInsideCurrentWorkspace() {
        String token = registerAndLogin("project-owner");
        long userId = currentUserId(token);
        long workspaceId = createWorkspace(token);

        ResponseEntity<Map> response = createProject(token, workspaceId, Map.of(
                "name", "产品文档", "description", "需求与设计资料", "icon", "📚", "color", "#2563eb"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getLocation()).isNotNull();
        Map<String, Object> body = asMap(response.getBody());
        assertThat(body.get("id")).isNotNull();
        assertThat(((Number) body.get("workspaceId")).longValue()).isEqualTo(workspaceId);
        assertThat(((Number) body.get("createdBy")).longValue()).isEqualTo(userId);
        assertThat(body.get("name")).isEqualTo("产品文档");
        assertThat(body.get("description")).isEqualTo("需求与设计资料");
        assertThat(body.get("icon")).isEqualTo("📚");
        assertThat(body.get("color")).isEqualTo("#2563EB");
        assertThat(body.get("createdAt")).isNotNull();
        assertThat(body.get("updatedAt")).isNotNull();

        Map<String, Object> stored = jdbc.queryForMap(
                "SELECT workspace_id, created_by, color FROM project WHERE id = ?",
                body.get("id"));
        assertThat(((Number) stored.get("workspace_id")).longValue()).isEqualTo(workspaceId);
        assertThat(((Number) stored.get("created_by")).longValue()).isEqualTo(userId);
        assertThat(stored.get("color")).isEqualTo("#2563EB");
    }

    @Test
    void requiresWorkspaceContextHeader() {
        String token = registerAndLogin("project-missing-context");

        ResponseEntity<Map> response = createProject(token, null, validRequest());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("WORKSPACE_CONTEXT_REQUIRED");
    }

    @Test
    void hidesWorkspaceFromNonMemberWithoutWritingProject() {
        String ownerToken = registerAndLogin("project-owner");
        long workspaceId = createWorkspace(ownerToken);
        String otherToken = registerAndLogin("project-outsider");

        ResponseEntity<Map> response = createProject(otherToken, workspaceId, validRequest());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("WORKSPACE_NOT_FOUND");
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM project WHERE workspace_id = ?", Integer.class, workspaceId);
        assertThat(count).isZero();
    }

    @Test
    void rejectsGuestWorkspaceMember() {
        String ownerToken = registerAndLogin("project-owner");
        long workspaceId = createWorkspace(ownerToken);
        String guestToken = registerAndLogin("project-guest");
        long guestId = currentUserId(guestToken);
        jdbc.update("""
                INSERT INTO workspace_member (workspace_id, user_id, role, created_at, updated_at)
                VALUES (?, ?, 'GUEST', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                """, workspaceId, guestId);

        ResponseEntity<Map> response = createProject(guestToken, workspaceId, validRequest());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("PROJECT_CREATION_FORBIDDEN");
    }

    @Test
    void rejectsMalformedColor() {
        String token = registerAndLogin("project-color");
        long workspaceId = createWorkspace(token);
        Map<String, Object> request = new java.util.HashMap<>(validRequest());
        request.put("color", "blue");

        ResponseEntity<Map> response = createProject(token, workspaceId, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        Map<String, Object> body = asMap(response.getBody());
        assertThat(body.get("code")).isEqualTo("VALIDATION_FAILED");
        assertThat(asMap(body.get("errors"))).containsKey("color");
    }

    private ResponseEntity<Map> createProject(String token, Long workspaceId, Map<String, Object> request) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (workspaceId != null) {
            headers.set("X-Workspace-Id", workspaceId.toString());
        }
        return rest.exchange(PROJECTS, HttpMethod.POST, new HttpEntity<>(request, headers), Map.class);
    }

    private long createWorkspace(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Map> response = rest.exchange(WORKSPACES, HttpMethod.POST,
                new HttpEntity<>(Map.of("name", "项目测试空间"), headers), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private long currentUserId(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        ResponseEntity<Map> response = rest.exchange(CURRENT_USER, HttpMethod.GET,
                new HttpEntity<>(headers), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private String registerAndLogin(String prefix) {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<Map> registered = rest.postForEntity(REGISTER,
                Map.of("email", email, "displayName", "项目用户", "password", PASSWORD), Map.class);
        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        ResponseEntity<Map> login = rest.postForEntity(LOGIN,
                Map.of("email", email, "password", PASSWORD), Map.class);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        return String.valueOf(asMap(login.getBody()).get("accessToken"));
    }

    private static Map<String, Object> validRequest() {
        return Map.of("name", "协作项目", "description", "项目描述", "icon", "📁", "color", "#4F46E5");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
