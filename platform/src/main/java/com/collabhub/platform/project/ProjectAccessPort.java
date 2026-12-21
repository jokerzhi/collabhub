package com.collabhub.platform.project;

import java.util.Optional;

/**
 * 跨模块读取项目有效权限的端口。
 *
 * <p>workspace 提供实现，document 和 file 只依赖 platform，避免业务模块互相 import。
 *
 * @date 2026-12-21 15:32
 */
public interface ProjectAccessPort {

    Optional<ProjectAccess> findAccess(long workspaceId, long projectId, long userId);

    /** 仅供回收站恢复授权使用；普通读取必须调用 findAccess。 */
    Optional<ProjectAccess> findAccessIncludingDeleted(long workspaceId, long projectId, long userId);
}
