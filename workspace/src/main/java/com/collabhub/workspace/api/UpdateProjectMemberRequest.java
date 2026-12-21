package com.collabhub.workspace.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 新增或修改项目成员角色请求。
 *
 * @date 2026-12-21 15:32
 */
public record UpdateProjectMemberRequest(
        @NotBlank(message = "项目角色不能为空")
        @Pattern(regexp = "READER|WRITER|MANAGER", message = "项目角色只能是 READER、WRITER 或 MANAGER")
        String role
) {
}
