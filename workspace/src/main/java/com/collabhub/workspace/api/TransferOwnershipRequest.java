package com.collabhub.workspace.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * FR-WS-005 转让空间所有权。新所有者由当前 OWNER 明确指定。
 *
 * @date 2026-12-22 11:15
 */
public record TransferOwnershipRequest(
        @NotNull(message = "新所有者 ID 不能为空")
        @Positive(message = "新所有者 ID 必须是大于等于 1 的整数")
        Long newOwnerId
) {
}
