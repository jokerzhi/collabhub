package com.collabhub.workspace.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * FR-WS-003 创建空间邀请。角色不能为 OWNER，所有权只能通过独立转让流程变更。
 *
 * @date 2026-12-22 11:15
 */
public record InviteMemberRequest(
        @NotBlank(message = "受邀邮箱不能为空")
        @Email(message = "受邀邮箱格式不正确")
        @Size(max = 254, message = "受邀邮箱长度不能超过 254 个字符")
        String email,

        @NotBlank(message = "空间角色不能为空")
        @Pattern(regexp = "ADMIN|MEMBER|GUEST", message = "邀请角色只能是 ADMIN、MEMBER 或 GUEST")
        String role
) {
}
