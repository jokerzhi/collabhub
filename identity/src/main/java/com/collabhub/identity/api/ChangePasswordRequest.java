package com.collabhub.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * FR-AUTH-006 修改密码请求。
 *
 * <p>该 DTO 只在身份模块的 HTTP 边界承载明文密码；格式校验由 Bean Validation 完成，
 * 字母与数字组合等安全规则由 PasswordPolicy 统一校验。密码不会被响应或日志输出。
 *
 * @param currentPassword 当前密码，用于确认操作者仍掌握原凭证
 * @param newPassword 新密码，保存前由 Service 转为 Argon2id 哈希
 *
 * @date 2026-12-21 13:36
 */
public record ChangePasswordRequest(

        @NotBlank(message = "当前密码不能为空")
        @Size(max = 128, message = "当前密码长度不能超过 128 个字符")
        String currentPassword,

        @NotBlank(message = "新密码不能为空")
        @Size(min = 8, max = 128, message = "新密码长度必须在 8 到 128 个字符之间")
        String newPassword
) {
}
