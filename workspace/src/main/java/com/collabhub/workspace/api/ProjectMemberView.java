package com.collabhub.workspace.api;

import java.time.Instant;

/**
 * 项目成员公开视图，不包含空间成员或用户内部字段。
 *
 * @date 2026-12-21 15:32
 */
public record ProjectMemberView(
        Long projectId,
        Long userId,
        String role,
        Instant createdAt,
        Instant updatedAt
) {
}
