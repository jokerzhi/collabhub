package com.collabhub.identity.api;

import jakarta.validation.constraints.NotBlank;

/**
 * FR-AUTH-004 刷新会话的请求。
 *
 * @param refreshToken 客户端保存的 refresh token 原文；服务端只计算并保存其 SHA-256 哈希
 *
 * @date 2026-12-18 15:53
 */
public record RefreshSessionRequest(
        @NotBlank(message = "refreshToken 不能为空")
        String refreshToken
) {
}
