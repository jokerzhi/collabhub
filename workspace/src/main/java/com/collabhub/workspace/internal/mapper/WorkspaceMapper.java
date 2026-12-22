package com.collabhub.workspace.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.workspace.internal.entity.WorkspaceEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * workspace 表的基础 Mapper；业务规则和事务由 Service 负责。
 *
 * @date 2026-12-18 15:23
 */
@Mapper
public interface WorkspaceMapper extends BaseMapper<WorkspaceEntity> {

    /**
     * 锁定有效空间根记录。所有成员关系写操作共用这把锁，
     * 否则两个并发转让或改角色请求可能基于同一旧 OWNER 做决策。
     */
    @Select("""
            SELECT id FROM workspace
            WHERE id = #{workspaceId} AND deleted_at IS NULL AND status <> 'DELETED'
            FOR UPDATE
            """)
    Long lockActiveById(@Param("workspaceId") long workspaceId);
}
