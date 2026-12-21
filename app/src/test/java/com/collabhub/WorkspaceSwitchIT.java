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
 * FR-WS-002 空间列表与切换的端到端测试。
 *
 * <p>客户端保存当前空间 ID，并在请求中携带 X-Workspace-Id；服务端只根据数据库中的
 * 有效成员关系建立上下文，非成员得到 404，不能通过猜测 ID 探测其他空间。
 *
 * @date 2026-12-18 15:23
 */
@Testcontainers
@SpringBootTest(properties = "spring.profiles.active=test", classes = CollabHubApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WorkspaceSwitchIT {

    private static final String REGISTER = "/api/v1/identity/users";
    private static final String LOGIN = "/api/v1/identity/sessions";
    private static final String WORKSPACES = "/api/v1/workspaces";
    private static final String CURRENT = "/api/v1/workspaces/current";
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
    void listsOnlyWorkspacesJoinedByCurrentUser() {
        String token = registerAndLogin("list");
        long firstId = createWorkspace(token, "第一个空间");
        long secondId = createWorkspace(token, "第二个空间");

        ResponseEntity<List> response = get(token, WORKSPACES, null, List.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<Map<String, Object>> workspaces = response.getBody();
        assertThat(workspaces).hasSize(2);
        assertThat(workspaces).extracting(w -> ((Number) w.get("id")).longValue())
                .containsExactlyInAnyOrder(firstId, secondId);
        assertThat(workspaces).extracting(w -> w.get("role")).containsOnly("OWNER");
    }

    @Test
    void switchesCurrentWorkspaceUsingHeader() {
        String token = registerAndLogin("switch");
        long workspaceId = createWorkspace(token, "当前空间");

        ResponseEntity<Map> response = get(token, CURRENT, workspaceId, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> body = asMap(response.getBody());
        assertThat(((Number) body.get("id")).longValue()).isEqualTo(workspaceId);
        assertThat(body.get("name")).isEqualTo("当前空间");
        assertThat(body.get("role")).isEqualTo("OWNER");
    }

    @Test
    void requiresWorkspaceHeaderWhenReadingCurrentWorkspace() {
        String token = registerAndLogin("missing");

        ResponseEntity<Map> response = get(token, CURRENT, null, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("WORKSPACE_CONTEXT_REQUIRED");
    }

    @Test
    void hidesWorkspaceFromAnotherUser() {
        String ownerToken = registerAndLogin("owner");
        long ownerWorkspaceId = createWorkspace(ownerToken, "他人空间");
        String otherToken = registerAndLogin("other");

        ResponseEntity<Map> response = get(otherToken, CURRENT, ownerWorkspaceId, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(asMap(response.getBody()).get("code")).isEqualTo("WORKSPACE_NOT_FOUND");
    }

    private long createWorkspace(String token, String name) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Map> response = rest.exchange(WORKSPACES, HttpMethod.POST,
                new HttpEntity<>(Map.of("name", name), headers), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return ((Number) asMap(response.getBody()).get("id")).longValue();
    }

    private String registerAndLogin(String prefix) {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<Map> registered = rest.postForEntity(REGISTER,
                Map.of("email", email, "displayName", "空间用户", "password", PASSWORD), Map.class);
        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        ResponseEntity<Map> login = rest.postForEntity(LOGIN,
                Map.of("email", email, "password", PASSWORD), Map.class);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        return String.valueOf(asMap(login.getBody()).get("accessToken"));
    }

    private <T> ResponseEntity<T> get(String token, String url, Long workspaceId, Class<T> responseType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        if (workspaceId != null) {
            headers.set("X-Workspace-Id", workspaceId.toString());
        }
        return rest.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), responseType);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
