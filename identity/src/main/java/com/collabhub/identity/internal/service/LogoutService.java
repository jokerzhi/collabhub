package com.collabhub.identity.internal.service;

import com.collabhub.identity.internal.repository.UserSessionRepository;
import com.collabhub.identity.internal.security.AccessTokenBlacklist;
import com.collabhub.identity.internal.security.JwtTokenIssuer;
import com.collabhub.platform.error.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

import static java.util.Objects.requireNonNull;

/**
 * FR-AUTH-005 当前设备与全设备登出。
 *
 * <p>当前登出严格按 Redis 黑名单 → 数据库会话的顺序执行。Redis 失败时数据库不变；
 * 数据库失败时黑名单仍然保留，重试不会产生旧 token 复活窗口。全设备登出依赖逐请求会话检查，
 * 不需要枚举其他设备的 jti。本类不解析 HTTP 或 JWT 签名。
 *
 * @date 2026-12-22 13:23
 */
@Service
public class LogoutService {

    private final UserSessionRepository sessions;
    private final AccessTokenBlacklist blacklist;
    private final Clock clock;

    public LogoutService(UserSessionRepository sessions, AccessTokenBlacklist blacklist, Clock clock) {
        this.sessions = requireNonNull(sessions);
        this.blacklist = requireNonNull(blacklist);
        this.clock = requireNonNull(clock);
    }

    /**
     * 吊销当前 access token 及其绑定会话。
     *
     * @param userId 当前认证用户 ID
     * @param sessionId 当前会话 ID，必须与 claims 中 sid 一致
     * @param claims 已通过过滤器的 jti / exp / sid 声明
     * @throws BusinessException claims 与用户上下文不匹配时返回 401；Redis 失败返回 503
     */
    @Transactional
    public void logoutCurrent(long userId, long sessionId, JwtTokenIssuer.AccessTokenClaims claims) {
        requireNonNull(claims);
        if (claims.userId() != userId || claims.sessionId() != sessionId) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "INVALID_ACCESS_TOKEN",
                    "访问令牌与当前会话不一致");
        }
        blacklist.revoke(claims.jti(), claims.expiresAt());
        sessions.revokeCurrent(sessionId, userId, "LOGOUT", clock.instant());
    }

    /** 吊销该用户全部有效会话；access 与 refresh 后续都会因数据库会话状态被拒绝。 */
    @Transactional
    public void logoutAll(long userId) {
        sessions.revokeAllActive(userId, "LOGOUT_ALL", clock.instant());
    }
}
