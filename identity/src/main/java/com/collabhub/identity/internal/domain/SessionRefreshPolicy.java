package com.collabhub.identity.internal.domain;

import java.time.Instant;

/**
 * refresh token 是否允许轮换的纯业务规则。
 *
 * <p>已轮换的旧令牌必须单独判为 REPLAY，而不是普通无效：只有这个区别能触发
 * “吊销该用户全部会话”的安全动作。到达过期时刻即失效，不保留一秒的边界宽限。
 *
 * @date 2026-12-18 15:53
 */
public final class SessionRefreshPolicy {

    private SessionRefreshPolicy() {
    }

    public static SessionRefreshDecision evaluate(SessionRefreshState state, Instant now) {
        if (state.rotatedToSessionId() != null || "ROTATED".equals(state.revokeReason())) {
            return SessionRefreshDecision.REPLAY;
        }
        if (state.revokedAt() != null || !state.expiresAt().isAfter(now)) {
            return SessionRefreshDecision.INVALID;
        }
        return SessionRefreshDecision.VALID;
    }
}
