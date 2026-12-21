package com.collabhub.identity.internal.service;

import com.collabhub.identity.api.ChangePasswordRequest;
import com.collabhub.identity.internal.domain.PasswordPolicy;
import com.collabhub.identity.internal.repository.UserAccountRepository;
import com.collabhub.identity.internal.repository.UserSessionRepository;
import com.collabhub.platform.error.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static java.util.Objects.requireNonNull;

/**
 * FR-AUTH-006：校验旧密码并更新当前用户的密码凭证。
 *
 * <p>凭证行在事务内加锁，避免两个并发改密请求都基于同一个旧密码通过校验后相互覆盖。
 * 密码更新和其他会话吊销在同一事务提交；当前会话由 access token 中的会话 ID 识别并保留。
 *
 * <p>不负责：access token 验签、当前用户识别和 HTTP 响应组装，这些分别由认证过滤器与控制器完成。
 *
 * @date 2026-12-21 13:36
 */
@Service
public class ChangePasswordService {

    private final UserAccountRepository accounts;
    private final UserSessionRepository sessions;
    private final PasswordEncoder passwordEncoder;

    public ChangePasswordService(UserAccountRepository accounts,
                                 UserSessionRepository sessions,
                                 PasswordEncoder passwordEncoder) {
        this.accounts = requireNonNull(accounts);
        this.sessions = requireNonNull(sessions);
        this.passwordEncoder = requireNonNull(passwordEncoder);
    }

    /**
     * 修改密码并吊销除当前会话外的全部有效会话。
     *
     * @param userId 已通过 Bearer 认证的用户 ID
     * @param currentSessionId 当前 access token 绑定的会话 ID，该会话必须保留
     * @param request 旧密码与符合复杂度要求的新密码
     * @throws BusinessException 新密码过弱时返回 400，旧密码不匹配时返回 401
     */
    @Transactional
    public void changePassword(long userId, long currentSessionId, ChangePasswordRequest request) {
        PasswordPolicy.validate(request.newPassword());

        String storedHash = accounts.findPasswordHashForUpdate(userId)
                .orElseThrow(ChangePasswordService::invalidCurrentPassword);
        if (!passwordEncoder.matches(request.currentPassword(), storedHash)) {
            throw invalidCurrentPassword();
        }

        Instant now = Instant.now();
        accounts.updatePassword(userId, passwordEncoder.encode(request.newPassword()), now);
        sessions.revokeOtherActive(userId, currentSessionId, "PASSWORD_CHANGED", now);
    }

    private static BusinessException invalidCurrentPassword() {
        return new BusinessException(HttpStatus.UNAUTHORIZED,
                "INVALID_CURRENT_PASSWORD", "当前密码不正确");
    }
}
