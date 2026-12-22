package com.collabhub.identity.internal.service;

import com.collabhub.identity.api.PasswordResetConfirmRequest;
import com.collabhub.identity.api.PasswordResetRequest;
import com.collabhub.identity.api.PasswordResetResponse;
import com.collabhub.identity.api.UserView;
import com.collabhub.identity.internal.domain.PasswordPolicy;
import com.collabhub.identity.internal.repository.PasswordResetRepository;
import com.collabhub.identity.internal.repository.PasswordResetRepository.PasswordResetToken;
import com.collabhub.identity.internal.repository.UserAccountRepository;
import com.collabhub.identity.internal.repository.UserSessionRepository;
import com.collabhub.identity.internal.security.PasswordResetTokenFactory;
import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.mail.MailGateway;
import com.collabhub.platform.mail.MailMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * FR-AUTH-007 密码重置邮件与确认。
 *
 * <p>请求只对 ACTIVE 账号产生副作用，其余邮箱统一 202，防止账号枚举。
 * 确认时在令牌行锁和凭证行锁内完成消费、Argon2id 密码更新及全会话吊销。
 * 邮件在主事务提交后发送，SMTP 失败不泄露令牌也不回滚已签发记录；重新请求即可生成新令牌。
 * 本类不处理 Bearer 认证、HTTP 响应组装或用户注册。
 *
 * @date 2026-12-22 13:23
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final Duration TOKEN_TTL = Duration.ofMinutes(30);
    private static final PasswordResetResponse ACCEPTED = new PasswordResetResponse("ACCEPTED");

    private final UserAccountRepository accounts;
    private final PasswordResetRepository resets;
    private final UserSessionRepository sessions;
    private final PasswordResetTokenFactory tokenFactory;
    private final PasswordEncoder passwordEncoder;
    private final MailGateway mailGateway;
    private final String resetUrl;
    private final Clock clock;

    public PasswordResetService(UserAccountRepository accounts,
                                PasswordResetRepository resets,
                                UserSessionRepository sessions,
                                PasswordResetTokenFactory tokenFactory,
                                PasswordEncoder passwordEncoder,
                                MailGateway mailGateway,
                                @Value("${app.mail.password-reset-url}") String resetUrl,
                                Clock clock) {
        this.accounts = requireNonNull(accounts);
        this.resets = requireNonNull(resets);
        this.sessions = requireNonNull(sessions);
        this.tokenFactory = requireNonNull(tokenFactory);
        this.passwordEncoder = requireNonNull(passwordEncoder);
        this.mailGateway = requireNonNull(mailGateway);
        this.resetUrl = requireNonNull(resetUrl);
        this.clock = requireNonNull(clock);
    }

    /**
     * 受理重置邮件请求。
     *
     * @param request 待查询邮箱，大小写和首尾空格不影响结果
     * @return 始终为 ACCEPTED；只有 ACTIVE 账号会写令牌并在提交后发信
     */
    @Transactional
    public PasswordResetResponse request(PasswordResetRequest request) {
        requireNonNull(request);
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        Optional<UserView> user = accounts.findViewByEmail(email);
        if (user.isEmpty() || !"ACTIVE".equals(user.get().status())) {
            return ACCEPTED;
        }

        Instant now = clock.instant();
        PasswordResetTokenFactory.IssuedToken issued = tokenFactory.issue();
        long tokenId = resets.issue(user.get().id(), issued.tokenHash(), now.plus(TOKEN_TTL), now);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deliverSafely(tokenId, user.get(), issued.rawToken());
                }
            });
        } else {
            deliverSafely(tokenId, user.get(), issued.rawToken());
        }
        return ACCEPTED;
    }

    /**
     * 消费有效令牌、更新密码并吊销全部会话。
     *
     * @param request 原始重置令牌和符合密码策略的新密码
     * @throws BusinessException 弱密码返回 400；无效、过期、已消费或已替换令牌返回 410
     */
    @Transactional
    public void confirm(PasswordResetConfirmRequest request) {
        requireNonNull(request);
        PasswordPolicy.validate(request.newPassword());
        PasswordResetToken token = resets.findByHashForUpdate(
                        PasswordResetTokenFactory.hash(request.token()))
                .orElseThrow(PasswordResetService::invalidToken);
        Instant now = clock.instant();
        if (token.consumedAt() != null || token.invalidatedAt() != null || !token.expiresAt().isAfter(now)) {
            throw invalidToken();
        }
        UserView user = accounts.findViewById(token.userId()).orElseThrow(PasswordResetService::invalidToken);
        if (!"ACTIVE".equals(user.status())) {
            throw invalidToken();
        }

        // 同时锁凭证行，避免重置和“修改密码”并发时相互覆盖。
        accounts.findPasswordHashForUpdate(user.id()).orElseThrow(PasswordResetService::invalidToken);
        if (!resets.consume(token.id(), now)) {
            throw invalidToken();
        }
        accounts.updatePassword(user.id(), passwordEncoder.encode(request.newPassword()), now);
        sessions.revokeAllActive(user.id(), "PASSWORD_RESET", now);
    }

    private void deliverSafely(long tokenId, UserView user, String rawToken) {
        try {
            String separator = resetUrl.contains("?") ? "&" : "?";
            String link = resetUrl + separator + "token=" + rawToken;
            String text = """
                    你好，%s：

                    请在 30 分钟内打开以下链接重置 CollabHub 密码：
                    %s

                    链接只能使用一次，重置成功后所有设备都会退出。如果这不是你的操作，请忽略本邮件。
                    """.formatted(user.displayName(), link);
            mailGateway.send(new MailMessage(user.email(), "CollabHub 密码重置", text));
        } catch (RuntimeException ex) {
            // 不下发令牌、不回滚已提交记录；相同邮箱再次请求会作废旧令牌并生成新链接。
            log.warn("密码重置邮件投递失败，tokenId={}, errorType={}", tokenId, ex.getClass().getSimpleName());
        }
    }

    private static BusinessException invalidToken() {
        return new BusinessException(HttpStatus.GONE, "PASSWORD_RESET_TOKEN_INVALID",
                "重置链接无效、已使用或已过期，请重新请求密码重置");
    }
}
