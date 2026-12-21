package com.collabhub.identity.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.identity.internal.entity.UserCredentialEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * {@code user_credential} 的数据访问接口。
 *
 * <p>目前改密使用 {@code selectPasswordHashForUpdate} 加行锁，其余常规操作由
 * {@link BaseMapper} 完成，避免并发改密都通过旧密码校验后相互覆盖。
 *
 * <p>唯一约束 {@code uk_user_credential_user_type (user_id, credential_type)} 在数据库层
 * 保证"一个用户每种登录方式只有一条"，所以这里不需要先查后插。
 *
 * @date 2026-10-26 16:19
 */
@Mapper
public interface UserCredentialMapper extends BaseMapper<UserCredentialEntity> {

    /** 改密事务读取并锁定密码凭证；OAuth 凭证不参与旧密码校验。 */
    @Select("""
            SELECT password_hash
            FROM user_credential
            WHERE user_id = #{userId} AND credential_type = 'PASSWORD'
            FOR UPDATE
            """)
    String selectPasswordHashForUpdate(@Param("userId") long userId);
}
