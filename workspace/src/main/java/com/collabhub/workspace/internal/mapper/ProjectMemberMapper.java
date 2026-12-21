package com.collabhub.workspace.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.workspace.internal.entity.ProjectMemberEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 项目成员数据访问；upsert 由唯一索引保证重复请求不产生重复行。
 *
 * @date 2026-12-21 15:32
 */
@Mapper
public interface ProjectMemberMapper extends BaseMapper<ProjectMemberEntity> {

    @Insert("""
            INSERT INTO project_member (workspace_id, project_id, user_id, role, created_at, updated_at)
            VALUES (#{workspaceId}, #{projectId}, #{userId}, #{role}, #{now}, #{now})
            ON DUPLICATE KEY UPDATE role = VALUES(role), deleted_at = NULL, updated_at = VALUES(updated_at)
            """)
    int upsert(@Param("workspaceId") long workspaceId,
               @Param("projectId") long projectId,
               @Param("userId") long userId,
               @Param("role") String role,
               @Param("now") LocalDateTime now);
}
