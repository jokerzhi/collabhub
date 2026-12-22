package com.collabhub.workspace.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * FR-WS-003 接受空间邀请。目标空间和受邀邮箱均由服务端根据令牌确定。
 *
 * @date 2026-12-22 11:15
 */
public record AcceptInvitationRequest(
        @NotBlank(message = "邀请令牌不能为空")
        @Size(max = 512, message = "邀请令牌长度不能超过 512 个字符")
        String token
) {
}
