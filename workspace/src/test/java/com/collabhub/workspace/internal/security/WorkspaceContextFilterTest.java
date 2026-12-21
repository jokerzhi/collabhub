package com.collabhub.workspace.internal.security;

import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.security.CurrentUser;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.WorkspaceView;
import com.collabhub.workspace.internal.repository.WorkspaceMembershipReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 空间上下文过滤器的单元测试。覆盖成员校验、请求头缺失或非法、
 * 跨空间访问以及请求结束后的 ThreadLocal 清理。
 *
 * @date 2026-12-18 15:37
 */
class WorkspaceContextFilterTest {

    private static final CurrentUser USER =
            new CurrentUser(3L, 10L, "user@example.com", "用户", "ACTIVE", Instant.now());

    private final FakeMembershipReader memberships = new FakeMembershipReader();
    private final AtomicReference<Exception> resolvedException = new AtomicReference<>();
    private final HandlerExceptionResolver exceptionResolver = (request, response, handler, ex) -> {
        resolvedException.set(ex);
        return null;
    };
    private final WorkspaceContextFilter filter = new WorkspaceContextFilter(memberships, exceptionResolver);

    @BeforeEach
    void authenticateUser() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(USER, null, List.of()));
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
        WorkspaceContextHolder.clear();
    }

    @Test
    void establishesWorkspaceContextDuringRequestAndClearsItAfterwards() throws Exception {
        WorkspaceView workspace = workspace(7L, "OWNER");
        memberships.result = Optional.of(workspace);
        MockHttpServletRequest request = requestWithWorkspace("7");
        AtomicReference<WorkspaceContext> contextDuringRequest = new AtomicReference<>();
        MockFilterChain chain = new MockFilterChain(new jakarta.servlet.http.HttpServlet() {
            @Override
            protected void service(jakarta.servlet.http.HttpServletRequest req,
                                   jakarta.servlet.http.HttpServletResponse res) {
                contextDuringRequest.set(WorkspaceContextHolder.current().orElseThrow());
            }
        });

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(contextDuringRequest.get()).isEqualTo(new WorkspaceContext(7L, "OWNER"));
        assertThat(WorkspaceContextHolder.current()).isEmpty();
        assertThat(memberships.requestedWorkspaceId).isEqualTo(7L);
        assertThat(memberships.requestedUserId).isEqualTo(3L);
    }

    @Test
    void ignoresMissingWorkspaceHeader() throws Exception {
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(memberships.lookupCount).isZero();
        assertThat(WorkspaceContextHolder.current()).isEmpty();
    }

    @Test
    void rejectsMalformedWorkspaceId() throws Exception {
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(requestWithWorkspace("not-a-number"), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(resolvedException.get())
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("INVALID_WORKSPACE_CONTEXT");
    }

    @Test
    void returnsNotFoundWhenUserIsNotWorkspaceMember() throws Exception {
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(requestWithWorkspace("99"), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(resolvedException.get())
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WORKSPACE_NOT_FOUND");
    }

    private static MockHttpServletRequest requestWithWorkspace(String value) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Workspace-Id", value);
        return request;
    }

    private static WorkspaceView workspace(long id, String role) {
        return new WorkspaceView(id, "空间", "workspace-" + id, "ACTIVE", role, Instant.now());
    }

    private static final class FakeMembershipReader implements WorkspaceMembershipReader {
        private Optional<WorkspaceView> result = Optional.empty();
        private long requestedWorkspaceId;
        private long requestedUserId;
        private int lookupCount;

        @Override
        public Optional<WorkspaceView> findActiveMembership(long workspaceId, long userId) {
            lookupCount++;
            requestedWorkspaceId = workspaceId;
            requestedUserId = userId;
            return result;
        }
    }
}
