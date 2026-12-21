package com.collabhub.workspace.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * FR-PRJ-001 创建项目请求。
 *
 * <p>请求只包含项目展示资料。workspaceId、createdBy 和时间不能由客户端指定，
 * 分别由经过成员校验的空间上下文、认证用户和服务端时钟生成。
 *
 * @param name 项目名称，非空白且最长 64 个字符
 * @param description 可选描述，null 时保存为空字符串
 * @param icon 可选图标，null 或空白时使用默认文件夹图标
 * @param color 可选 #RRGGBB 颜色，null 时使用默认颜色
 *
 * @date 2026-12-21 14:23
 */
public record CreateProjectRequest(

        @NotBlank(message = "项目名称不能为空")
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
