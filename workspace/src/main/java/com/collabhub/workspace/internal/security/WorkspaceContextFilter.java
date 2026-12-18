package com.collabhub.workspace.internal.security;

import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.security.CurrentUser;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.WorkspaceView;
import com.collabhub.workspace.internal.repository.WorkspaceMembershipReader;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;

import static java.util.Objects.requireNonNull;

/**
 * 根据 X-Workspace-Id 为请求建立经过成员校验的空间上下文。
 *
 * <p>过滤器以最低优先级注册，从而位于 Spring Security 过滤器链之后、Controller 之前。
 * 没有请求头时只建立用户上下文，不强制选择空间；只有需要空间数据的接口才调用
 * WorkspaceContextHolder.require()。这样公开接口和空间列表仍可匿名规则正常工作。
 *
 * @date 2026-12-18 15:37
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class WorkspaceContextFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Workspace-Id";

    private final WorkspaceMembershipReader memberships;
    private final HandlerExceptionResolver exceptionResolver;

    public WorkspaceContextFilter(WorkspaceMembershipReader memberships,
                                  @Qualifier("handlerExceptionResolver")
                                  HandlerExceptionResolver exceptionResolver) {
        this.memberships = requireNonNull(memberships);
        this.exceptionResolver = requireNonNull(exceptionResolver);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String rawWorkspaceId = request.getHeader(HEADER);
        if (!StringUtils.hasText(rawWorkspaceId)) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            long workspaceId = parseWorkspaceId(rawWorkspaceId);
            CurrentUser user = currentUser();
            WorkspaceView workspace = memberships.findActiveMembership(workspaceId, user.id())
                    .orElseThrow(WorkspaceContextFilter::workspaceNotFound);
            WorkspaceContextHolder.set(new WorkspaceContext(workspace.id(), workspace.role()));
        } catch (BusinessException ex) {
            exceptionResolver.resolveException(request, response, null, ex);
            return;
        }

        try {
            filterChain.doFilter(request, response);
        } finally {
            WorkspaceContextHolder.clear();
        }
    }

    private static long parseWorkspaceId(String value) {
        try {
            long workspaceId = Long.parseLong(value.trim());
            if (workspaceId <= 0) {
                throw new NumberFormatException("workspaceId must be positive");
            }
            return workspaceId;
        } catch (NumberFormatException ex) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "INVALID_WORKSPACE_CONTEXT", "X-Workspace-Id 必须是有效的空间 ID");
        }
    }

    private static CurrentUser currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof CurrentUser user)) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED,
                    "AUTHENTICATION_REQUIRED", "请先登录");
        }
        return user;
    }

    private static BusinessException workspaceNotFound() {
        // 对非成员统一返回 404，避免通过 403 与 404 的差异探测空间是否存在（FR-WS-009）
        return new BusinessException(HttpStatus.NOT_FOUND,
                "WORKSPACE_NOT_FOUND", "空间不存在或不可访问");
    }
}
