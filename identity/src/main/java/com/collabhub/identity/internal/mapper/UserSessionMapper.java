package com.collabhub.identity.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.collabhub.identity.internal.entity.UserSessionEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * user_session 的数据访问。
 *
 * <p>刷新时使用 SELECT ... FOR UPDATE 锁住当前令牌行，防止同一令牌被两个并发请求同时轮换。
 * 重放时的全量吊销由独立事务提交，不能被外层返回 401 的异常回滚。
 *
 * @date 2026-10-26 16:19
 */
@Mapper
public interface UserSessionMapper extends BaseMapper<UserSessionEntity> {

    /** 按令牌哈希读取并锁定会话；不存在时返回 null。 */
    @Select("""
            SELECT id, user_id, refresh_token_hash, device_name, ip_address, user_agent,
                   created_at, last_used_at, expires_at, rotated_to_session_id, revoked_at, revoke_reason
            FROM user_session
            WHERE refresh_token_hash = #{hash}
            FOR UPDATE
            """)
    UserSessionEntity selectByHashForUpdate(@Param("hash") String hash);

    /** 正常轮换：保留旧哈希，并记录新会话、使用时刻和 ROTATED 原因。 */
    @Update("""
            UPDATE user_session
            SET rotated_to_session_id = #{newSessionId},
                revoked_at = #{now},
                revoke_reason = 'ROTATED',
                last_used_at = #{now}
            WHERE id = #{oldSessionId} AND revoked_at IS NULL
            """)
    int markRotated(@Param("oldSessionId") long oldSessionId,
                    @Param("newSessionId") long newSessionId,
                    @Param("now") LocalDateTime now);

    /** 重放或安全事件：吊销该用户所有仍有效的会话，返回受影响行数。 */
    @Update("""
            UPDATE user_session
            SET revoked_at = #{now}, revoke_reason = #{reason}
            WHERE user_id = #{userId} AND revoked_at IS NULL
            """)
    int revokeAllActive(@Param("userId") long userId,
                        @Param("reason") String reason,
                        @Param("now") LocalDateTime now);

    /** 修改密码：仅吊销其他设备，保留发起操作的当前会话。 */
    @Update("""
            UPDATE user_session
            SET revoked_at = #{now}, revoke_reason = #{reason}
            WHERE user_id = #{userId} AND id <> #{currentSessionId} AND revoked_at IS NULL
            """)
    int revokeOtherActive(@Param("userId") long userId,
                          @Param("currentSessionId") long currentSessionId,
                          @Param("reason") String reason,
                          @Param("now") LocalDateTime now);

    /** 当前设备登出：同时限定 sessionId 和 userId，避免跨用户吊销。 */
    @Update("""
            UPDATE user_session
            SET revoked_at = #{now}, revoke_reason = #{reason}
            WHERE id = #{sessionId} AND user_id = #{userId} AND revoked_at IS NULL
            """)
    int revokeCurrent(@Param("sessionId") long sessionId,
                      @Param("userId") long userId,
                      @Param("reason") String reason,
                      @Param("now") LocalDateTime now);
}
