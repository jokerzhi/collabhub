package com.collabhub.workspace.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.workspace.internal.entity.ProjectEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * {@code project} 表的数据访问接口。
 *
 * <p>创建使用 BaseMapper 插入并回填自增主键。后续查询必须同时带 workspace_id 和
 * deleted_at 条件，不能只按项目 ID 读取，否则会绕过空间隔离。
 *
 * @date 2026-12-21 14:23
 */
@Mapper
public interface ProjectMapper extends BaseMapper<ProjectEntity> {

    @Select("""
            SELECT COUNT(*)
            FROM project p
            JOIN project_member pm ON pm.project_id = p.id AND pm.workspace_id = p.workspace_id
            WHERE p.workspace_id = #{workspaceId}
              AND p.deleted_at IS NULL
              AND pm.user_id = #{userId}
              AND pm.deleted_at IS NULL
            """)
    long countAuthorizedByWorkspace(@Param("workspaceId") long workspaceId,
                                    @Param("userId") long userId);

    @Select("""
            SELECT p.*
            FROM project p
            JOIN project_member pm ON pm.project_id = p.id AND pm.workspace_id = p.workspace_id
            WHERE p.workspace_id = #{workspaceId}
              AND p.deleted_at IS NULL
              AND pm.user_id = #{userId}
              AND pm.deleted_at IS NULL
            ORDER BY p.created_at DESC, p.id DESC
            LIMIT #{size} OFFSET #{offset}
            """)
    List<ProjectEntity> selectAuthorizedPage(@Param("workspaceId") long workspaceId,
                                             @Param("userId") long userId,
                                             @Param("offset") long offset,
                                             @Param("size") int size);
}
