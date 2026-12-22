package com.collabhub.identity.internal.service;

import com.collabhub.identity.internal.repository.UserAccountRepository;
import com.collabhub.platform.identity.IdentityPort;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * {@link IdentityPort} 的 identity 模块适配器。
 *
 * <p>把平台端口转换成账号 Repository 查询，向 workspace 隐藏账号表和状态枚举。
 * 本类不处理邀请权限，也不创建或修改用户。
 *
 * @date 2026-12-22 08:18
 */
@Component
public class IdentityAdapter implements IdentityPort {

    private final UserAccountRepository accounts;

    public IdentityAdapter(UserAccountRepository accounts) {
        this.accounts = requireNonNull(accounts);
    }

    @Override
    public boolean isVerified(long userId) {
        return accounts.isVerified(userId);
    }

    @Override
    public Optional<Long> findVerifiedUserId(String email) {
        return accounts.findVerifiedUserId(email.trim().toLowerCase(Locale.ROOT));
    }
}
