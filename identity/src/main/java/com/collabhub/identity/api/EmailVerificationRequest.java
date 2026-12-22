package com.collabhub.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 确认邮箱验证的请求。
 *
 * <p>只允许客户端提交原始令牌，账号 ID 和邮箱由服务端根据令牌确定，
 * 防止调用方指定其他账号。本 DTO 不承载密码或会话令牌。
 *
 * @param token Base64URL 验证令牌
 * @date 2026-12-22 08:18
 */
public record EmailVerificationRequest(
        @NotBlank(message = "验证令牌不能为空")
        @Size(max = 512, message = "验证令牌长度不能超过 512 个字符")
        String token
) {
}
