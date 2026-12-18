package com.collabhub.workspace.api;

import java.time.Instant;

/**
 * 创建或读取工作空间时返回的公开视图。
 *
 * @param id         空间 ID，也是后续业务数据的租户边界 ID
 * @param name       展示名称
 * @param slug       服务端生成的唯一 URL 标识
 * @param status     ACTIVE / ARCHIVED / DELETED
 * @param role       当前调用者在该空间中的角色，创建时固定为 OWNER
 * @param createdAt 创建时间，数据库中按 UTC 存储
 *
 * @date 2026-12-18 15:23
 */
public record WorkspaceView(
        Long id,
        String name,
        String slug,
        String status,
        String role,
        Instant createdAt
) {
}
