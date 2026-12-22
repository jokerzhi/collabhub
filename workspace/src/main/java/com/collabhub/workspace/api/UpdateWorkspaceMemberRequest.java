package com.collabhub.workspace.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * FR-WS-004 修改空间成员角色。OWNER 不在允许值内，防止绕过所有权转让。
 *
 * @date 2026-12-22 11:15
 */
public record UpdateWorkspaceMemberRequest(
        @NotBlank(message = "空间角色不能为空")
        @Pattern(regexp = "ADMIN|MEMBER|GUEST", message = "空间角色只能是 ADMIN、MEMBER 或 GUEST")
        String role
) {
}
