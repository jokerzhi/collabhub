package com.collabhub.identity.internal.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.collabhub.identity.internal.domain.SessionRefreshState;
import com.collabhub.identity.internal.entity.UserSessionEntity;
import com.collabhub.identity.internal.mapper.UserSessionMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * 登录会话的持久化适配层。
 *
 * <p>数据库只保存 refresh token 的 SHA-256 哈希。刷新时通过行锁读取会话，返回不含
 * 令牌原文和哈希的不可变快照；所有 DATETIME 都在此处按 UTC 与 Instant 互转。
 *
 * @date 2026-10-25 16:18
 */
@Repository
public class UserSessionRepository {

    private final UserSessionMapper sessionMapper;

    public UserSessionRepository(UserSessionMapper sessionMapper) {
        this.sessionMapper = requireNonNull(sessionMapper);
    }

    /**
     * 写入一条会话。
     *
     * @return 新会话的自增主键，刷新轮换时用于连接旧会话与新会话
     */
    public long insert(long userId,
                       String refreshTokenHash,
                       String ipAddress,
                       String userAgent,
                       Instant createdAt,
                       Instant expiresAt) {
        UserSessionEntity entity = new UserSessionEntity();
        entity.setUserId(userId);
        entity.setRefreshTokenHash(refreshTokenHash);
        entity.setIpAddress(truncate(ipAddress, 45));
        entity.setUserAgent(truncate(userAgent, 512));
        entity.setCreatedAt(utc(createdAt));
        entity.setLastUsedAt(utc(createdAt));
        entity.setExpiresAt(utc(expiresAt));

        sessionMapper.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("插入 user_session 后没有拿到自增主键");
        }
        return entity.getId();
    }

    /** 按哈希查会话 ID，用于测试和诊断。 */
    public Long findIdByHash(String refreshTokenHash) {
        UserSessionEntity entity = sessionMapper.selectOne(
                new LambdaQueryWrapper<UserSessionEntity>()
                        .select(UserSessionEntity::getId)
                        .eq(UserSessionEntity::getRefreshTokenHash, refreshTokenHash));

        return entity == null ? null : entity.getId();
    }

    /** 刷新时读取并锁定当前会话，防止同一 refresh token 被并发轮换。 */
    public Optional<UserSessionSnapshot> findForUpdate(String refreshTokenHash) {
        return Optional.ofNullable(sessionMapper.selectByHashForUpdate(refreshTokenHash))
                .map(UserSessionRepository::toSnapshot);
    }

    /** 将当前会话标记为已轮换；行锁确保同一时刻只有一个请求完成此操作。 */
    public void markRotated(long oldSessionId, long newSessionId, Instant now) {
        int updated = sessionMapper.markRotated(oldSessionId, newSessionId, utc(now));
        if (updated != 1) {
            throw new IllegalStateException("会话已被其他请求轮换或吊销，sessionId=" + oldSessionId);
        }
    }

    /** 吊销用户全部有效会话，返回实际更新的行数。 */
    public int revokeAllActive(long userId, String reason, Instant now) {
        return sessionMapper.revokeAllActive(userId, reason, utc(now));
    }

    /** 当前设备登出只吊销绑定会话；已吊销时返回 0，调用方无需暴露会话历史。 */
    public int revokeCurrent(long sessionId, long userId, String reason, Instant now) {
        return sessionMapper.revokeCurrent(sessionId, userId, reason, utc(now));
    }

    /** 改密时保留当前会话，只让其他设备的 access/refresh token 失效。 */
    public int revokeOtherActive(long userId, long currentSessionId, String reason, Instant now) {
        return sessionMapper.revokeOtherActive(userId, currentSessionId, reason, utc(now));
    }

    /** access token 每次认证都检查所属会话，确保改密或重放后的吊销立即生效。 */
    public boolean isActive(long sessionId, long userId, Instant now) {
        Long count = sessionMapper.selectCount(new LambdaQueryWrapper<UserSessionEntity>()
                .eq(UserSessionEntity::getId, sessionId)
                .eq(UserSessionEntity::getUserId, userId)
                .isNull(UserSessionEntity::getRevokedAt)
                .gt(UserSessionEntity::getExpiresAt, utc(now)));
        return count == 1;
    }

    private static UserSessionSnapshot toSnapshot(UserSessionEntity entity) {
        return new UserSessionSnapshot(entity.getId(), entity.getUserId(), entity.getIpAddress(),
                entity.getUserAgent(), instant(entity.getExpiresAt()), instant(entity.getRevokedAt()),
                entity.getRevokeReason(), entity.getRotatedToSessionId());
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    /**
     * 刷新流程使用的会话快照，不包含令牌原文或哈希。
     */
    public record UserSessionSnapshot(
            long id,
            long userId,
            String ipAddress,
            String userAgent,
            Instant expiresAt,
            Instant revokedAt,
            String revokeReason,
            Long rotatedToSessionId
    ) {
        public SessionRefreshState toRefreshState() {
            return new SessionRefreshState(expiresAt, revokedAt, revokeReason, rotatedToSessionId);
        }
    }
}
