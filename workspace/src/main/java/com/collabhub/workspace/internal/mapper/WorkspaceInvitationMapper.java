package com.collabhub.workspace.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.workspace.internal.entity.WorkspaceInvitationEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 邀请表数据访问。消费 SQL 同时检查过期和终态，行锁之外再保留原子条件兜底。
 *
 * @date 2026-12-22 11:15
 */
@Mapper
public interface WorkspaceInvitationMapper extends BaseMapper<WorkspaceInvitationEntity> {

    @Select("""
            SELECT * FROM workspace_invitation
            WHERE token_hash = #{tokenHash}
            FOR UPDATE
            """)
    WorkspaceInvitationEntity selectByHashForUpdate(@Param("tokenHash") String tokenHash);

    @Update("""
            UPDATE workspace_invitation
            SET accepted_at = #{now}, updated_at = #{now}
            WHERE id = #{id}
              AND accepted_at IS NULL
              AND revoked_at IS NULL
              AND expires_at > #{now}
            """)
    int consume(@Param("id") long id, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE workspace_invitation
            SET revoked_at = #{now}, updated_at = #{now}
            WHERE id = #{id} AND accepted_at IS NULL AND revoked_at IS NULL
            """)
    int revoke(@Param("id") long id, @Param("now") LocalDateTime now);
}
