package com.collabhub.workspace.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * FR-WS-001 创建工作空间的请求。
 *
 * @param name 空间名称；去掉首尾空白后为 2–64 字符。slug 由服务端生成，客户端不能指定
 *
 * @date 2026-12-18 15:23
 */
public record CreateWorkspaceRequest(
        @NotBlank(message = "空间名称不能为空")
        @Size(min = 2, max = 64, message = "空间名称长度必须在 2 到 64 之间")
        String name
) {
}
