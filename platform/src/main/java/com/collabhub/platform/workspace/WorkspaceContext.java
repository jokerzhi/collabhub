package com.collabhub.platform.workspace;

/**
 * 当前请求已经验证过成员关系的空间上下文。
 *
 * @param workspaceId 当前空间 ID，由 X-Workspace-Id 指定并经服务端成员校验
 * @param role        当前用户在该空间中的角色，用于后续 RBAC 判断
 *
 * @date 2026-12-18 15:37
 */
public record WorkspaceContext(long workspaceId, String role) {
}
