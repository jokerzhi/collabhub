package com.collabhub.identity.internal.domain;

import java.time.Instant;

/**
 * 刷新判定所需的会话快照，不包含令牌原文或哈希。
 *
 * @param expiresAt          过期时刻
 * @param revokedAt          吊销时刻；null 表示仍有效
 * @param revokeReason       ROTATED / LOGOUT / REPLAY / PASSWORD_CHANGED 等
 * @param rotatedToSessionId 已轮换到的新会话 ID；null 表示尚未轮换
 *
 * @date 2026-12-18 15:53
 */
public record SessionRefreshState(
        Instant expiresAt,
        Instant revokedAt,
        String revokeReason,
        Long rotatedToSessionId
) {
}
