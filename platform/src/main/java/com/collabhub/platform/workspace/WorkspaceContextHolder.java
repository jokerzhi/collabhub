package com.collabhub.platform.workspace;

import com.collabhub.platform.error.BusinessException;
import org.springframework.http.HttpStatus;

import java.util.Optional;

/**
 * 在当前请求线程中保存已验证的空间上下文。
 *
 * <p>虚拟线程同样适用：每个请求在自己的虚拟线程中执行。WorkspaceContextFilter 必须在
 * finally 中清理，避免线程池或容器线程复用时把旧空间泄漏给下一个请求。
 *
 * @date 2026-12-18 15:37
 */
public final class WorkspaceContextHolder {

    private static final ThreadLocal<WorkspaceContext> CURRENT = new ThreadLocal<>();

    private WorkspaceContextHolder() {
    }

    public static Optional<WorkspaceContext> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /**
     * 返回当前空间；调用方要求空间上下文但客户端未提供时返回 400。
     */
    public static WorkspaceContext require() {
        return current().orElseThrow(() -> new BusinessException(HttpStatus.BAD_REQUEST,
                "WORKSPACE_CONTEXT_REQUIRED", "请先在请求头 X-Workspace-Id 中指定当前空间"));
    }

    public static void set(WorkspaceContext context) {
        CURRENT.set(context);
    }

    public static void clear() {
        CURRENT.remove();
    }
}
