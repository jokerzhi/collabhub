package com.collabhub.identity.internal.security;

import java.time.Instant;

/**
 * access token 黑名单端口。实现必须保证 revoke 失败时抛出异常，不能让登出继续写数据库，
 * 否则调用方会误以为“当前 token 已立即失效”的安全前提已经建立。
 *
 * @date 2026-12-22 13:23
 */
public interface AccessTokenBlacklist {

    /**
     * 将 jti 拉黑至原令牌过期时刻。
     *
     * @param jti JWT 唯一标识，不包含用户资料
     * @param expiresAt 原 access token 的过期时间
     */
    void revoke(String jti, Instant expiresAt);

    /**
     * 查询 jti 是否已吊销；基础设施失败时抛 503，而不是误报为有效或无效 token。
     */
    boolean isRevoked(String jti);
}
