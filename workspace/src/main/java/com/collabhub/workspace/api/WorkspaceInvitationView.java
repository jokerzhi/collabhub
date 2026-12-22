package com.collabhub.workspace.api;

import java.time.Instant;

/**
 * 空间邀请公开视图。原始令牌只允许出现在邮件链接中，不进入该响应。
 *
 * @date 2026-12-22 11:15
 */
public record WorkspaceInvitationView(
        Long id,
        Long workspaceId,
        String email,
        String role,
        String status,
        Instant expiresAt,
        Instant createdAt
) {
}
