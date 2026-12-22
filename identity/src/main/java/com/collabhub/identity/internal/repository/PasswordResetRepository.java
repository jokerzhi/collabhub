package com.collabhub.identity.internal.repository;

import com.collabhub.identity.internal.entity.PasswordResetEntity;
import com.collabhub.identity.internal.mapper.PasswordResetMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * 密码重置令牌的持久化适配层，负责 UTC 转换并隐藏 MyBatis 类型。
 * 签发时作废旧令牌；消费由带状态条件的 SQL 完成。本类不更新密码或发送邮件。
 *
 * @date 2026-12-22 13:23
 */
@Repository
public class PasswordResetRepository {

    private final PasswordResetMapper mapper;

    public PasswordResetRepository(PasswordResetMapper mapper) {
        this.mapper = requireNonNull(mapper);
    }

    /** 作废该用户未消费令牌并插入新记录，返回自增主键供提交后投递使用。 */
    public long issue(long userId, String tokenHash, Instant expiresAt, Instant now) {
        mapper.invalidateOutstanding(userId, utc(now));
        PasswordResetEntity entity = new PasswordResetEntity();
        entity.setUserId(userId);
        entity.setTokenHash(tokenHash);
        entity.setExpiresAt(utc(expiresAt));
        entity.setCreatedAt(utc(now));
        entity.setUpdatedAt(utc(now));
        mapper.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("插入 password_reset 后没有拿到自增主键");
        }
        return entity.getId();
    }

    /** 锁定令牌记录，保证并发确认最多一个事务成功。 */
    public Optional<PasswordResetToken> findByHashForUpdate(String tokenHash) {
        return Optional.ofNullable(mapper.selectByHashForUpdate(tokenHash)).map(PasswordResetRepository::toToken);
    }

    public boolean consume(long id, Instant now) {
        return mapper.consume(id, utc(now)) == 1;
    }

    private static PasswordResetToken toToken(PasswordResetEntity e) {
        return new PasswordResetToken(e.getId(), e.getUserId(), instant(e.getExpiresAt()),
                instant(e.getConsumedAt()), instant(e.getInvalidatedAt()));
    }

    private static LocalDateTime utc(Instant value) {
        return LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    /** 确认流程的最小读模型，不包含哈希、邮箱或其他账号资料。 */
    public record PasswordResetToken(long id, long userId, Instant expiresAt,
                                     Instant consumedAt, Instant invalidatedAt) {
    }
}
