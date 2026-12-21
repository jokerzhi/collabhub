package com.collabhub.workspace.api;

import java.time.Instant;

/**
 * 创建或读取项目时返回的公开视图。
 *
 * <p>该 DTO 不暴露软删除标记等持久化细节；workspaceId 和 createdBy 用于让调用方
 * 核对租户及创建者，但不代表客户端可以在后续请求中任意指定它们。
 *
 * @date 2026-12-21 14:23
 */
public record ProjectView(
        Long id,
        Long workspaceId,
        String name,
        String description,
        String icon,
        String color,
        Long createdBy,
        Instant createdAt,
        Instant updatedAt
) {
}
