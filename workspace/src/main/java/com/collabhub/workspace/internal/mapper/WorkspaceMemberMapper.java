package com.collabhub.workspace.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.workspace.internal.entity.WorkspaceEntity;
import com.collabhub.workspace.internal.entity.WorkspaceMemberEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * workspace_member 表的数据访问；所有查询都同时限制有效成员和有效空间。
 *
 * @date 2026-12-18 15:23
 */
@Mapper
public interface WorkspaceMemberMapper extends BaseMapper<WorkspaceMemberEntity> {

    /** 查询用户当前可访问的空间，按最近创建倒序并以唯一 ID 保证稳定排序。 */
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

    /** 查询一个用户在指定空间的有效成员关系；任何一侧被软删除都查不到。 */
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
}
