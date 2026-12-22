package com.collabhub.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * FR-AUTH-007 消费密码重置令牌并设置新密码。用户身份只由令牌确定，不能由请求体指定。
 *
 * @date 2026-12-22 13:23
 */
public record PasswordResetConfirmRequest(
        @NotBlank(message = "重置令牌不能为空")
        @Size(max = 512, message = "重置令牌长度不能超过 512 个字符")
        String token,

        @NotBlank(message = "新密码不能为空")
        @Size(min = 8, max = 128, message = "新密码长度必须在 8 到 128 个字符之间")
        String newPassword
) {
}
