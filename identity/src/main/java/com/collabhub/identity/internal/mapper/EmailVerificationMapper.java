package com.collabhub.identity.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.identity.internal.entity.EmailVerificationEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 邮箱验证记录的数据访问。
 *
 * <p>行锁和带状态条件的 UPDATE 用于防止并发确认重复消费；投递更新不接触令牌原文。
 * 不负责有效期判断、账号状态流转和邮件内容组装。
 *
 * @date 2026-12-22 08:18
 */
@Mapper
public interface EmailVerificationMapper extends BaseMapper<EmailVerificationEntity> {

    @Select("SELECT * FROM email_verification WHERE token_hash = #{tokenHash} FOR UPDATE")
    EmailVerificationEntity selectByHashForUpdate(@Param("tokenHash") String tokenHash);

    @Update("""
            UPDATE email_verification
            SET invalidated_at = #{now}, updated_at = #{now}
            WHERE user_id = #{userId} AND consumed_at IS NULL AND invalidated_at IS NULL
            """)
    int invalidateOutstanding(@Param("userId") long userId, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE email_verification SET consumed_at = #{now}, updated_at = #{now}
            WHERE id = #{id} AND consumed_at IS NULL AND invalidated_at IS NULL
            """)
    int consume(@Param("id") long id, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE email_verification
            SET delivery_status = 'SENT', delivery_attempted_at = #{now}, delivered_at = #{now},
                delivery_error = NULL, updated_at = #{now}
            WHERE id = #{id}
            """)
    int markDeliverySent(@Param("id") long id, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE email_verification
            SET delivery_status = 'FAILED', delivery_attempted_at = #{now},
                delivery_error = #{error}, updated_at = #{now}
            WHERE id = #{id}
            """)
    int markDeliveryFailed(@Param("id") long id, @Param("error") String error,
                           @Param("now") LocalDateTime now);
}
