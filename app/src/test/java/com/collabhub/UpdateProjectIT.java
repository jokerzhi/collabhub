package com.collabhub;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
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
 * M2-12 项目修改、删除和恢复集成测试。
 *
 * @date 2026-12-21 15:32
 */
@Testcontainers
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UpdateProjectIT {

    private static final String PASSWORD = "Passw0rd!";
    @Container static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.35")
            .withDatabaseName("collabhub").withUsername("collabhub").withPassword("collabhub_dev_pwd");

    @DynamicPropertySource static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
    }

    @Autowired TestRestTemplate rest;
    @Autowired JdbcTemplate jdbc;

    @Test
    void ownerUpdatesDeletesAndRestoresProject() {
        String owner = registerAndLogin("update-owner");
        long workspace = createWorkspace(owner);
        long project = createProject(owner, workspace, "原名称");

        ResponseEntity<Map> updated = exchange(owner, workspace, "PATCH", "/api/v1/projects/" + project,
                Map.of("name", "新名称", "color", "#a1b2c3"), Map.class);
        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(asMap(updated.getBody()).get("name")).isEqualTo("新名称");
        assertThat(asMap(updated.getBody()).get("color")).isEqualTo("#A1B2C3");

        ResponseEntity<Void> deleted = exchange(owner, workspace, "DELETE", "/api/v1/projects/" + project,
                null, Void.class);
        assertThat(deleted.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(getProject(owner, workspace, project).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Map<String, Object> list = asMap(exchange(owner, workspace, "GET", "/api/v1/projects", null, Map.class).getBody());
        assertThat(((Number) list.get("total")).longValue()).isZero();

        ResponseEntity<Map> restored = exchange(owner, workspace, "POST", "/api/v1/projects/" + project + "/restore",
                null, Map.class);
        assertThat(restored.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getProject(owner, workspace, project).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM project WHERE id=?", Boolean.class, project)).isTrue();
    }

    @Test
    void writerCannotUpdateButManagerCan() {
        String owner = registerAndLogin("update-owner");
        long workspace = createWorkspace(owner);
        long project = createProject(owner, workspace, "权限项目");
        String member = registerAndLogin("update-member");
        long memberId = currentUserId(member);
        seedWorkspaceMember(workspace, memberId, "MEMBER");
        putMember(owner, workspace, project, memberId, "WRITER");

        ResponseEntity<Map> forbidden = exchange(member, workspace, "PATCH", "/api/v1/projects/" + project,
                Map.of("name", "访客修改"), Map.class);
        assertThat(forbidden.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(asMap(forbidden.getBody()).get("code")).isEqualTo("PROJECT_MANAGEMENT_FORBIDDEN");

        putMember(owner, workspace, project, memberId, "MANAGER");
        ResponseEntity<Map> updated = exchange(member, workspace, "PATCH", "/api/v1/projects/" + project,
                Map.of("name", "经理修改"), Map.class);
        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private ResponseEntity<Map> getProject(String token, long workspace, long project) {
        return exchange(token, workspace, "GET", "/api/v1/projects/" + project, null, Map.class);
    }

    private void putMember(String token, long workspace, long project, long userId, String role) {
        ResponseEntity<Map> response = exchange(token, workspace, "PUT",
                "/api/v1/projects/" + project + "/members/" + userId, Map.of("role", role), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private void seedWorkspaceMember(long workspace, long userId, String role) {
        jdbc.update("INSERT INTO workspace_member(workspace_id,user_id,role,created_at,updated_at) VALUES(?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))",
                workspace, userId, role);
    }

    private long createProject(String token, long workspace, String name) {
        ResponseEntity<Map> response = exchange(token, workspace, "POST", "/api/v1/projects", Map.of("name", name), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private long createWorkspace(String token) {
        ResponseEntity<Map> response = exchange(token, null, "POST", "/api/v1/workspaces", Map.of("name", "写操作空间"), Map.class);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private long currentUserId(String token) {
        ResponseEntity<Map> response = exchange(token, null, "GET", "/api/v1/identity/users/me", null, Map.class);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private String registerAndLogin(String prefix) {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        rest.postForEntity("/api/v1/identity/users", Map.of("email", email, "displayName", "项目用户", "password", PASSWORD), Map.class);
        ResponseEntity<Map> login = rest.postForEntity("/api/v1/identity/sessions", Map.of("email", email, "password", PASSWORD), Map.class);
        return String.valueOf(asMap(login.getBody()).get("accessToken"));
    }

    private <T> ResponseEntity<T> exchange(String token, Long workspace, String method, String url, Object body, Class<T> type) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (workspace != null) headers.set("X-Workspace-Id", workspace.toString());
        return rest.exchange(url, HttpMethod.valueOf(method), new HttpEntity<>(body, headers), type);
    }

    @SuppressWarnings("unchecked") static Map<String, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
