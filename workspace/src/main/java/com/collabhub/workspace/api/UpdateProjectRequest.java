package com.collabhub.workspace.api;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * M2-12 修改项目资料请求；null 表示该字段保持不变。
 *
 * @date 2026-12-21 15:32
 */
public record UpdateProjectRequest(
        @Size(min = 1, max = 64, message = "项目名称长度必须在 1 到 64 之间")
        String name,
        @Size(max = 500, message = "项目描述长度不能超过 500 个字符")
        String description,
        @Size(max = 32, message = "项目图标长度不能超过 32 个字符")
        String icon,
        @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "项目颜色必须是 #RRGGBB 格式")
        String color
) {
}
