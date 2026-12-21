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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * FR-PRJ-001 项目分页列表的真实 HTTP 与 MySQL 集成测试。
 *
 * <p>覆盖统一分页字段、稳定排序、末页和空页、非法参数、跨空间 404 及 GUEST 空列表。
 *
 * @date 2026-12-21 14:43
 */
@Testcontainers
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ListProjectsIT {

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
    void returnsStablePagesAndEmptyPageBeyondTheEnd() {
        String token = registerAndLogin("list-owner");
        long workspaceId = createWorkspace(token);
        long first = createProject(token, workspaceId, "第一个项目");
        long second = createProject(token, workspaceId, "第二个项目");
        long third = createProject(token, workspaceId, "第三个项目");

        ResponseEntity<Map> pageOneResponse = list(token, workspaceId, "1", "2");
        assertThat(pageOneResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> pageOne = asMap(pageOneResponse.getBody());
        assertThat(pageOne.get("page")).isEqualTo(1);
        assertThat(pageOne.get("size")).isEqualTo(2);
        assertThat(((Number) pageOne.get("total")).longValue()).isEqualTo(3L);
        assertThat(records(pageOne)).extracting(p -> ((Number) p.get("id")).longValue())
                .containsExactly(third, second);

        Map<String, Object> pageTwo = asMap(list(token, workspaceId, "2", "2").getBody());
        assertThat(((Number) pageTwo.get("total")).longValue()).isEqualTo(3L);
        assertThat(records(pageTwo)).extracting(p -> ((Number) p.get("id")).longValue())
                .containsExactly(first);

        Map<String, Object> emptyPage = asMap(list(token, workspaceId, "3", "2").getBody());
        assertThat(((Number) emptyPage.get("total")).longValue()).isEqualTo(3L);
        assertThat(records(emptyPage)).isEmpty();
    }

    @Test
    void rejectsInvalidPaginationParameters() {
        String token = registerAndLogin("list-pagination");
        long workspaceId = createWorkspace(token);

        ResponseEntity<Map> oversized = list(token, workspaceId, "1", "101");
        assertThat(oversized.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(asMap(oversized.getBody()).get("code")).isEqualTo("VALIDATION_FAILED");

        ResponseEntity<Map> malformed = list(token, workspaceId, "abc", "20");
        assertThat(malformed.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(asMap(malformed.getBody()).get("code")).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void requiresWorkspaceContext() {
        String token = registerAndLogin("list-context");

        ResponseEntity<Map> response = list(token, null, "1", "20");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("WORKSPACE_CONTEXT_REQUIRED");
    }

    @Test
    void hidesProjectsFromNonMember() {
        String owner = registerAndLogin("list-owner");
        long workspaceId = createWorkspace(owner);
        createProject(owner, workspaceId, "私有空间项目");
        String outsider = registerAndLogin("list-outsider");

        ResponseEntity<Map> response = list(outsider, workspaceId, "1", "20");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("WORKSPACE_NOT_FOUND");
    }

    @Test
    void returnsEmptyPageToGuestWithoutProjectGrants() {
        String owner = registerAndLogin("list-owner");
        long workspaceId = createWorkspace(owner);
        createProject(owner, workspaceId, "访客不可见项目");
        String guest = registerAndLogin("list-guest");
        long guestId = currentUserId(guest);
        jdbc.update("""
                INSERT INTO workspace_member (workspace_id, user_id, role, created_at, updated_at)
                VALUES (?, ?, 'GUEST', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                """, workspaceId, guestId);

        ResponseEntity<Map> response = list(guest, workspaceId, "1", "20");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> body = asMap(response.getBody());
        assertThat(((Number) body.get("total")).longValue()).isZero();
        assertThat(records(body)).isEmpty();
    }

    private ResponseEntity<Map> list(String token, Long workspaceId, String page, String size) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        if (workspaceId != null) {
            headers.set("X-Workspace-Id", workspaceId.toString());
        }
        return rest.exchange(PROJECTS + "?page=" + page + "&size=" + size,
                HttpMethod.GET, new HttpEntity<>(headers), Map.class);
    }

    private long createProject(String token, long workspaceId, String name) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Workspace-Id", String.valueOf(workspaceId));
        ResponseEntity<Map> response = rest.exchange(PROJECTS, HttpMethod.POST,
                new HttpEntity<>(Map.of("name", name), headers), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private long createWorkspace(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Map> response = rest.exchange(WORKSPACES, HttpMethod.POST,
                new HttpEntity<>(Map.of("name", "项目列表空间"), headers), Map.class);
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
                Map.of("email", email, "displayName", "列表用户", "password", PASSWORD), Map.class);
        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        ResponseEntity<Map> login = rest.postForEntity(LOGIN,
                Map.of("email", email, "password", PASSWORD), Map.class);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        return String.valueOf(asMap(login.getBody()).get("accessToken"));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> records(Map<String, Object> body) {
        return (List<Map<String, Object>>) body.get("records");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
