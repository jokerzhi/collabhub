package com.collabhub.identity.internal.security;

import com.collabhub.platform.error.BusinessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import static java.util.Objects.requireNonNull;

/**
 * 基于 Redis TTL 的 access token 黑名单。
 *
 * <p>key 只含随机 jti，value 不含用户资料；到期自动删除，避免黑名单无限增长。
 * Redis 故障统一转成 503，让客户端区分基础设施故障与凭证无效。
 *
 * @date 2026-12-22 13:23
 */
@Component
public class RedisAccessTokenBlacklist implements AccessTokenBlacklist {

    public static final String KEY_PREFIX = "identity:access-blacklist:";

    private final StringRedisTemplate redis;
    private final Clock clock;

    public RedisAccessTokenBlacklist(StringRedisTemplate redis, Clock clock) {
        this.redis = requireNonNull(redis);
        this.clock = requireNonNull(clock);
    }

    @Override
    public void revoke(String jti, Instant expiresAt) {
        requireNonNull(jti);
        requireNonNull(expiresAt);
        Duration ttl = Duration.between(clock.instant(), expiresAt);
        // 已过期 token 无需再占 Redis；继续吊销数据库会话仍由 LogoutService 完成。
        if (ttl.isZero() || ttl.isNegative()) {
            return;
        }
        try {
            redis.opsForValue().set(KEY_PREFIX + jti, "1", ttl);
        } catch (RuntimeException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    public boolean isRevoked(String jti) {
        requireNonNull(jti);
        try {
            return Boolean.TRUE.equals(redis.hasKey(KEY_PREFIX + jti));
        } catch (RuntimeException ex) {
            throw unavailable(ex);
        }
    }

    private static BusinessException unavailable(RuntimeException cause) {
        BusinessException failure = new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                "ACCESS_TOKEN_BLACKLIST_UNAVAILABLE", "令牌吊销服务暂不可用，请稍后重试");
        failure.initCause(cause);
        return failure;
    }
}
