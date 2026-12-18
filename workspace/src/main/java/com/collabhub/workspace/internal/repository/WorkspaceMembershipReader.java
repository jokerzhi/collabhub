package com.collabhub.workspace.internal.repository;

import com.collabhub.workspace.api.WorkspaceView;

import java.util.Optional;

/**
 * 空间成员关系的只读入口。
 *
 * <p>独立的小接口让认证过滤器只依赖成员查询，不接触空间创建等写操作；实现仍由
 * WorkspaceRepository 提供，其他模块不能直接调用 internal 包。
 *
 * @date 2026-12-18 15:37
 */
public interface WorkspaceMembershipReader {

    /**
     * 查询用户在指定空间中的有效成员关系。
     *
     * @return 空间、角色等公开信息；空间不存在、已删除或用户不是成员时都返回 empty
     */
    Optional<WorkspaceView> findActiveMembership(long workspaceId, long userId);
}
