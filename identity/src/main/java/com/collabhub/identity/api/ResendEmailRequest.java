package com.collabhub.identity.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 重发邮箱验证邮件的请求。
 *
 * <p>邮箱仅用于定位待验证账号，响应不会区分账号是否存在。
 * 本 DTO 不承载账号状态和投递结果。
 *
 * @param email 注册邮箱
 * @date 2026-12-22 08:18
 */
public record ResendEmailRequest(
        @NotBlank(message = "邮箱不能为空")
        @Email(message = "邮箱格式不正确")
        @Size(max = 254, message = "邮箱长度不能超过 254 个字符")
        String email
) {
}
