package com.collabhub.identity.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * FR-AUTH-007 请求密码重置邮件。邮箱是否属于 ACTIVE 账号由服务端统一处理，不在响应中泄露。
 *
 * @date 2026-12-22 13:23
 */
public record PasswordResetRequest(
        @NotBlank(message = "邮箱不能为空")
        @Email(message = "邮箱格式不正确")
        @Size(max = 254, message = "邮箱长度不能超过 254 个字符")
        String email
) {
}
