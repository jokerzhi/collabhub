package com.collabhub.workspace.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.workspace.internal.entity.WorkspaceEntity;
import com.collabhub.workspace.internal.entity.WorkspaceMemberEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * workspace_member 表的数据访问；普通查询同时限制有效成员和有效空间。
 * 成员写入必须先由 Service 锁定 workspace 根记录，再使用本 Mapper 修改角色或软删除。
 *
 * @date 2026-12-18 15:23
 */
@Mapper
public interface WorkspaceMemberMapper extends BaseMapper<WorkspaceMemberEntity> {

    @Select("""
            SELECT w.id, w.name, w.slug, w.status, w.created_at, m.role
            FROM workspace_member m
            JOIN workspace w ON w.id = m.workspace_id
            WHERE m.user_id = #{userId}
              AND m.deleted_at IS NULL
              AND w.deleted_at IS NULL
              AND w.status <> 'DELETED'
            ORDER BY w.created_at DESC, w.id DESC
            """)
    List<WorkspaceEntity> selectActiveByUserId(@Param("userId") long userId);

    @Select("""
            SELECT w.id, w.name, w.slug, w.status, w.created_at, m.role
            FROM workspace_member m
            JOIN workspace w ON w.id = m.workspace_id
            WHERE m.user_id = #{userId}
              AND w.id = #{workspaceId}
              AND m.deleted_at IS NULL
              AND w.deleted_at IS NULL
              AND w.status <> 'DELETED'
            """)
    WorkspaceEntity selectActiveMembership(@Param("workspaceId") long workspaceId,
                                           @Param("userId") long userId);

    /** 空间根锁已经串行化写入，这里再锁成员行，防止未来新增写入路径绕过成员状态检查。 */
    @Select("""
            SELECT * FROM workspace_member
            WHERE workspace_id = #{workspaceId} AND user_id = #{userId} AND deleted_at IS NULL
            FOR UPDATE
            """)
    WorkspaceMemberEntity selectActiveMemberForUpdate(@Param("workspaceId") long workspaceId,
                                                       @Param("userId") long userId);

    /** 唯一索引同时支撑首次加入和软删除后的恢复；created_at 保留首次加入时间。 */
    @Insert("""
            INSERT INTO workspace_member (workspace_id, user_id, role, created_at, updated_at)
            VALUES (#{workspaceId}, #{userId}, #{role}, #{now}, #{now})
            ON DUPLICATE KEY UPDATE role = VALUES(role), deleted_at = NULL, updated_at = VALUES(updated_at)
            """)
    int upsert(@Param("workspaceId") long workspaceId,
               @Param("userId") long userId,
               @Param("role") String role,
               @Param("now") LocalDateTime now);
}
