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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * M2-12 项目成员与 GUEST 授权集成测试。
 *
 * @date 2026-12-21 15:32
 */
@Testcontainers
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProjectMemberIT {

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
    void ownerAssignsListsUpdatesAndRemovesMember() {
        String owner = registerAndLogin("member-owner");
        long workspace = createWorkspace(owner);
        long project = createProject(owner, workspace, "成员项目");
        String member = registerAndLogin("member-user");
        long memberId = currentUserId(member);
        seedWorkspaceMember(workspace, memberId, "MEMBER");

        assertThat(putMember(owner, workspace, project, memberId, "WRITER").getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(putMember(owner, workspace, project, memberId, "MANAGER").getStatusCode()).isEqualTo(HttpStatus.OK);
        Integer rows = jdbc.queryForObject("SELECT COUNT(*) FROM project_member WHERE project_id=? AND user_id=?", Integer.class, project, memberId);
        assertThat(rows).isEqualTo(1);

        ResponseEntity<List> listed = exchange(owner, workspace, "GET", "/api/v1/projects/" + project + "/members", null, List.class);
        assertThat(listed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listed.getBody()).hasSize(1);
        Map<String, Object> view = asMap(listed.getBody().get(0));
        assertThat(view.get("role")).isEqualTo("MANAGER");

        ResponseEntity<Void> removed = exchange(owner, workspace, "DELETE", "/api/v1/projects/" + project + "/members/" + memberId, null, Void.class);
        assertThat(removed.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        listed = exchange(owner, workspace, "GET", "/api/v1/projects/" + project + "/members", null, List.class);
        assertThat(listed.getBody()).isEmpty();
    }

    @Test
    void guestOnlySeesExplicitlyGrantedProject() {
        String owner = registerAndLogin("member-owner");
        long workspace = createWorkspace(owner);
        long granted = createProject(owner, workspace, "授权项目");
        long hidden = createProject(owner, workspace, "未授权项目");
        String guest = registerAndLogin("member-guest");
        long guestId = currentUserId(guest);
        seedWorkspaceMember(workspace, guestId, "GUEST");

        Map<String, Object> empty = asMap(exchange(guest, workspace, "GET", "/api/v1/projects", null, Map.class).getBody());
        assertThat(((Number) empty.get("total")).longValue()).isZero();
        putMember(owner, workspace, granted, guestId, "READER");

        Map<String, Object> list = asMap(exchange(guest, workspace, "GET", "/api/v1/projects", null, Map.class).getBody());
        assertThat(((Number) list.get("total")).longValue()).isEqualTo(1);
        List<Map<String, Object>> records = (List<Map<String, Object>>) list.get("records");
        assertThat(((Number) records.get(0).get("id")).longValue()).isEqualTo(granted);
        assertThat(exchange(guest, workspace, "GET", "/api/v1/projects/" + granted, null, Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(exchange(guest, workspace, "GET", "/api/v1/projects/" + hidden, null, Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(exchange(guest, workspace, "PATCH", "/api/v1/projects/" + granted, Map.of("name", "越权"), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void rejectsTargetOutsideWorkspace() {
        String owner = registerAndLogin("member-owner");
        long workspace = createWorkspace(owner);
        long project = createProject(owner, workspace, "成员项目");
        String outsider = registerAndLogin("member-outsider");
        long outsiderId = currentUserId(outsider);

        ResponseEntity<Map> response = putMember(owner, workspace, project, outsiderId, "READER");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("WORKSPACE_MEMBER_NOT_FOUND");
    }

    private ResponseEntity<Map> putMember(String token, long workspace, long project, long userId, String role) {
        return exchange(token, workspace, "PUT", "/api/v1/projects/" + project + "/members/" + userId, Map.of("role", role), Map.class);
    }

    private void seedWorkspaceMember(long workspace, long userId, String role) {
        jdbc.update("INSERT INTO workspace_member(workspace_id,user_id,role,created_at,updated_at) VALUES(?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))", workspace, userId, role);
    }

    private long createProject(String token, long workspace, String name) {
        ResponseEntity<Map> response = exchange(token, workspace, "POST", "/api/v1/projects", Map.of("name", name), Map.class);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private long createWorkspace(String token) {
        ResponseEntity<Map> response = exchange(token, null, "POST", "/api/v1/workspaces", Map.of("name", "成员空间"), Map.class);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private long currentUserId(String token) {
        ResponseEntity<Map> response = exchange(token, null, "GET", "/api/v1/identity/users/me", null, Map.class);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private String registerAndLogin(String prefix) {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        rest.postForEntity("/api/v1/identity/users", Map.of("email", email, "displayName", "成员用户", "password", PASSWORD), Map.class);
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
