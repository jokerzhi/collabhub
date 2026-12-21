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
 * M2-11 / FR-PRJ-001 项目详情的真实 HTTP 与 MySQL 集成测试。
 *
 * <p>覆盖公开字段、跨空间隐藏、非成员、软删除、GUEST 和非法项目 ID。
 *
 * @date 2026-12-21 14:57
 */
@Testcontainers
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GetProjectIT {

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
    void returnsProjectDetailInsideCurrentWorkspace() {
        String token = registerAndLogin("detail-owner");
        long workspaceId = createWorkspace(token);
        long userId = currentUserId(token);
        long projectId = createProject(token, workspaceId);

        ResponseEntity<Map> response = getProject(token, workspaceId, String.valueOf(projectId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> body = asMap(response.getBody());
        assertThat(((Number) body.get("id")).longValue()).isEqualTo(projectId);
        assertThat(((Number) body.get("workspaceId")).longValue()).isEqualTo(workspaceId);
        assertThat(((Number) body.get("createdBy")).longValue()).isEqualTo(userId);
        assertThat(body.get("name")).isEqualTo("详情项目");
        assertThat(body.get("description")).isEqualTo("项目详细描述");
        assertThat(body.get("icon")).isEqualTo("📚");
        assertThat(body.get("color")).isEqualTo("#2563EB");
        assertThat(body.get("createdAt")).isNotNull();
        assertThat(body.get("updatedAt")).isNotNull();
    }

    @Test
    void hidesProjectFromAnotherWorkspace() {
        String owner = registerAndLogin("detail-owner");
        long ownerWorkspace = createWorkspace(owner);
        long projectId = createProject(owner, ownerWorkspace);
        String otherOwner = registerAndLogin("detail-other-owner");
        long otherWorkspace = createWorkspace(otherOwner);

        ResponseEntity<Map> response = getProject(otherOwner, otherWorkspace, String.valueOf(projectId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("PROJECT_NOT_FOUND");
    }

    @Test
    void hidesWorkspaceFromNonMember() {
        String owner = registerAndLogin("detail-owner");
        long workspaceId = createWorkspace(owner);
        long projectId = createProject(owner, workspaceId);
        String outsider = registerAndLogin("detail-outsider");

        ResponseEntity<Map> response = getProject(outsider, workspaceId, String.valueOf(projectId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("WORKSPACE_NOT_FOUND");
    }

    @Test
    void hidesSoftDeletedProject() {
        String token = registerAndLogin("detail-deleted");
        long workspaceId = createWorkspace(token);
        long projectId = createProject(token, workspaceId);
        jdbc.update("UPDATE project SET deleted_at = UTC_TIMESTAMP(3) WHERE id = ?", projectId);

        ResponseEntity<Map> response = getProject(token, workspaceId, String.valueOf(projectId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("PROJECT_NOT_FOUND");
    }

    @Test
    void hidesProjectFromGuestWithoutProjectGrant() {
        String owner = registerAndLogin("detail-owner");
        long workspaceId = createWorkspace(owner);
        long projectId = createProject(owner, workspaceId);
        String guest = registerAndLogin("detail-guest");
        long guestId = currentUserId(guest);
        jdbc.update("""
                INSERT INTO workspace_member (workspace_id, user_id, role, created_at, updated_at)
                VALUES (?, ?, 'GUEST', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                """, workspaceId, guestId);

        ResponseEntity<Map> response = getProject(guest, workspaceId, String.valueOf(projectId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("PROJECT_NOT_FOUND");
        assertThat(asMap(response.getBody())).doesNotContainKeys("name", "workspaceId", "createdBy");
    }

    @Test
    void rejectsInvalidProjectId() {
        String token = registerAndLogin("detail-invalid");
        long workspaceId = createWorkspace(token);

        ResponseEntity<Map> malformed = getProject(token, workspaceId, "abc");
        assertThat(malformed.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(asMap(malformed.getBody()).get("code")).isEqualTo("INVALID_PROJECT_ID");

        ResponseEntity<Map> negative = getProject(token, workspaceId, "-1");
        assertThat(negative.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(asMap(negative.getBody()).get("code")).isEqualTo("INVALID_PROJECT_ID");
    }

    @Test
    void requiresWorkspaceContext() {
        String token = registerAndLogin("detail-context");

        ResponseEntity<Map> response = getProject(token, null, "1");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("WORKSPACE_CONTEXT_REQUIRED");
    }

    private ResponseEntity<Map> getProject(String token, Long workspaceId, String projectId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        if (workspaceId != null) {
            headers.set("X-Workspace-Id", workspaceId.toString());
        }
        return rest.exchange(PROJECTS + "/" + projectId, HttpMethod.GET,
                new HttpEntity<>(headers), Map.class);
    }

    private long createProject(String token, long workspaceId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Workspace-Id", String.valueOf(workspaceId));
        ResponseEntity<Map> response = rest.exchange(PROJECTS, HttpMethod.POST,
                new HttpEntity<>(Map.of("name", "详情项目", "description", "项目详细描述",
                        "icon", "📚", "color", "#2563eb"), headers), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private long createWorkspace(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Map> response = rest.exchange(WORKSPACES, HttpMethod.POST,
                new HttpEntity<>(Map.of("name", "项目详情空间"), headers), Map.class);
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
                Map.of("email", email, "displayName", "详情用户", "password", PASSWORD), Map.class);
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
