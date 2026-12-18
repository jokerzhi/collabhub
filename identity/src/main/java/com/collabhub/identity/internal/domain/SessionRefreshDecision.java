package com.collabhub.identity.internal.domain;

/**
 * 刷新会话的判定：VALID 正常轮换，INVALID 普通拒绝，REPLAY 必须吊销全部会话。
 *
 * @date 2026-12-18 15:53
 */
public enum SessionRefreshDecision {
    VALID,
    INVALID,
    REPLAY
}
