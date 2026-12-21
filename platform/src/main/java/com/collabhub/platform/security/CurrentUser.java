package com.collabhub.platform.security;

import java.time.Instant;

/**
 * 当前请求已经完成认证的用户上下文。
 *
 * <p>放在 platform 是因为 workspace、document 等模块都需要用户 ID，但业务模块之间
 * 不允许互相依赖。它只承载公开的用户字段和会话 ID，不包含密码哈希、令牌或其他安全机密。
 * 会话 ID 用于改密、登出等操作识别当前设备，不能由客户端在请求体中自行指定。
 *
 * <p>该对象由 identity 模块的认证过滤器创建；其他模块只读取，不负责解析或签发令牌。
 *
 * @date 2026-12-18 15:23
 */
public record CurrentUser(
        long id,
        long sessionId,
        String email,
        String displayName,
        String status,
        Instant createdAt
) {
}
