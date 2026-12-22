package com.collabhub.identity.api;

/**
 * 密码重置邮件请求的防枚举响应；ACCEPTED 不代表目标邮箱存在或邮件已经送达。
 *
 * @date 2026-12-22 13:23
 */
public record PasswordResetResponse(String status) {
}
