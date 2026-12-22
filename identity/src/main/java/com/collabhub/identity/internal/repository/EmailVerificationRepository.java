package com.collabhub.identity.internal.repository;

import com.collabhub.identity.internal.entity.EmailVerificationEntity;
import com.collabhub.identity.internal.mapper.EmailVerificationMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * 邮箱验证令牌的持久化适配层。
 *
 * <p>把 Instant 与 UTC 数据库时间互相转换，并对 Service 隐藏 MyBatis 类型。
 * 签发新令牌时同时作废旧令牌；本类不生成随机数、不发送邮件，也不修改账号状态。
 *
 * @date 2026-12-22 08:18
 */
@Repository
public class EmailVerificationRepository {

    private static final int MAX_ERROR_LENGTH = 500;

    private final EmailVerificationMapper mapper;

    public EmailVerificationRepository(EmailVerificationMapper mapper) {
        this.mapper = requireNonNull(mapper);
    }

    /**
     * 在同一 Service 事务内作废旧令牌并插入新记录，返回新记录主键。
     */
    public long issue(long userId, String tokenHash, Instant expiresAt, Instant now) {
        mapper.invalidateOutstanding(userId, utc(now));
        EmailVerificationEntity entity = new EmailVerificationEntity();
        entity.setUserId(userId);
        entity.setTokenHash(tokenHash);
        entity.setExpiresAt(utc(expiresAt));
        entity.setDeliveryStatus("PENDING");
        entity.setCreatedAt(utc(now));
        entity.setUpdatedAt(utc(now));
        mapper.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("插入 email_verification 后没有拿到自增主键");
        }
        return entity.getId();
    }

    /** 按哈希锁定记录；消费和过期判断必须在同一事务内完成。 */
    public Optional<EmailVerificationToken> findByHashForUpdate(String tokenHash) {
        return Optional.ofNullable(mapper.selectByHashForUpdate(tokenHash)).map(this::toToken);
    }

    /** 给投递链路读取记录，不需要行锁，因为投递不会改变验证语义。 */
    public Optional<EmailVerificationToken> findById(long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toToken);
    }

    /** 消费令牌；受影响行数不是 1 时说明记录已被并发修改。 */
    public boolean consume(long id, Instant now) {
        return mapper.consume(id, utc(now)) == 1;
    }

    public void markDeliverySent(long id, Instant now) {
        mapper.markDeliverySent(id, utc(now));
    }

    public void markDeliveryFailed(long id, String error, Instant now) {
        String summary = error == null || error.isBlank() ? "SMTP 投递失败" : error;
        if (summary.length() > MAX_ERROR_LENGTH) {
            summary = summary.substring(0, MAX_ERROR_LENGTH);
        }
        mapper.markDeliveryFailed(id, summary, utc(now));
    }

    private EmailVerificationToken toToken(EmailVerificationEntity entity) {
        return new EmailVerificationToken(entity.getId(), entity.getUserId(), instant(entity.getExpiresAt()),
                instant(entity.getConsumedAt()), instant(entity.getInvalidatedAt()));
    }

    private static LocalDateTime utc(Instant value) {
        return LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    /** 验证所需的最小读模型，刻意不包含 tokenHash 和投递错误。 */
    public record EmailVerificationToken(
            long id,
            long userId,
            Instant expiresAt,
            Instant consumedAt,
            Instant invalidatedAt
    ) {
    }
}
