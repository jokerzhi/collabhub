package com.collabhub.workspace.api;

import java.time.Instant;

/**
 * 空间成员公开视图，不包含用户凭证、邀请令牌或软删除字段。
 *
 * @date 2026-12-22 11:15
 */
public record WorkspaceMemberView(
        Long workspaceId,
        Long userId,
        String role,
        Instant createdAt,
        Instant updatedAt
) {
}
