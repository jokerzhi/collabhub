package com.collabhub.identity.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.identity.internal.entity.PasswordResetEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 密码重置令牌数据访问。消费 SQL 同时检查过期和终态，避免仅依赖 Java 判断产生竞态。
 *
 * @date 2026-12-22 13:23
 */
@Mapper
public interface PasswordResetMapper extends BaseMapper<PasswordResetEntity> {

    @Update("""
            UPDATE password_reset SET invalidated_at = #{now}, updated_at = #{now}
            WHERE user_id = #{userId} AND consumed_at IS NULL AND invalidated_at IS NULL
            """)
    int invalidateOutstanding(@Param("userId") long userId, @Param("now") LocalDateTime now);

    @Select("SELECT * FROM password_reset WHERE token_hash = #{tokenHash} FOR UPDATE")
    PasswordResetEntity selectByHashForUpdate(@Param("tokenHash") String tokenHash);

    @Update("""
            UPDATE password_reset SET consumed_at = #{now}, updated_at = #{now}
            WHERE id = #{id} AND consumed_at IS NULL AND invalidated_at IS NULL AND expires_at > #{now}
            """)
    int consume(@Param("id") long id, @Param("now") LocalDateTime now);
}
