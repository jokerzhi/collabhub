package com.collabhub.identity.api;

import java.time.Instant;

/**
 * 邮箱验证确认或重发响应。
 *
 * <p>重发时只返回 ACCEPTED，验证时间为空且不会序列化，避免泄露账号是否存在。
 * 本响应不包含用户资料、原始令牌或会话信息。
 *
 * @param status ACTIVE 表示验证成功，ACCEPTED 表示重发请求已受理
 * @param emailVerifiedAt 验证成功的 UTC 时间，重发时为 null
 * @date 2026-12-22 08:18
 */
public record EmailVerificationResponse(String status, Instant emailVerifiedAt) {
}
