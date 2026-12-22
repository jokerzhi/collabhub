package com.collabhub.identity.internal.service;

import com.collabhub.identity.api.EmailVerificationResponse;
import com.collabhub.identity.api.UserView;
import com.collabhub.identity.internal.repository.EmailVerificationRepository;
import com.collabhub.identity.internal.repository.UserAccountRepository;
import com.collabhub.identity.internal.security.EmailVerificationTokenFactory;
import com.collabhub.platform.error.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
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
 * FR-AUTH-002 邮箱验证业务服务。
 *
 * <p>签发时只保存令牌哈希，并通过事务同步把投递推迟到提交之后；确认时在行锁内检查
 * 过期、消费和替换状态。重发对未知与已验证邮箱返回相同结果，避免账号枚举。
 * 本类不处理 HTTP 参数解析和 SMTP 协议。
 *
 * @date 2026-12-22 08:18
 */
@Service
public class EmailVerificationService {

    private static final Logger log = LoggerFactory.getLogger(EmailVerificationService.class);
    private static final Duration TOKEN_TTL = Duration.ofHours(24);
    private static final EmailVerificationResponse ACCEPTED =
            new EmailVerificationResponse("ACCEPTED", null);

    private final UserAccountRepository accounts;
    private final EmailVerificationRepository tokens;
    private final EmailVerificationTokenFactory tokenFactory;
    private final EmailVerificationDeliveryService delivery;
    private final Clock clock;

    public EmailVerificationService(UserAccountRepository accounts,
                                    EmailVerificationRepository tokens,
                                    EmailVerificationTokenFactory tokenFactory,
                                    EmailVerificationDeliveryService delivery,
                                    Clock clock) {
        this.accounts = requireNonNull(accounts);
        this.tokens = requireNonNull(tokens);
        this.tokenFactory = requireNonNull(tokenFactory);
        this.delivery = requireNonNull(delivery);
        this.clock = requireNonNull(clock);
    }

    /**
     * 为待验证用户签发新令牌，旧令牌在同一事务内失效；非 PENDING 用户不发送邮件。
     */
    @Transactional
    public void sendVerification(long userId) {
        UserView user = accounts.findViewById(userId)
                .orElseThrow(() -> new IllegalArgumentException("用户不存在，userId=" + userId));
        if (!"PENDING".equals(user.status())) {
            return;
        }
        Instant now = clock.instant();
        EmailVerificationTokenFactory.IssuedToken issued = tokenFactory.issue();
        long tokenId = tokens.issue(userId, issued.tokenHash(), now.plus(TOKEN_TTL), now);

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deliverSafely(tokenId, issued.rawToken());
                }
            });
        } else {
            deliverSafely(tokenId, issued.rawToken());
        }
    }

    /**
     * 消费有效令牌并激活账号；所有无效原因统一返回 410，避免暴露令牌历史状态。
     */
    @Transactional
    public EmailVerificationResponse confirm(String rawToken) {
        EmailVerificationRepository.EmailVerificationToken token = tokens
                .findByHashForUpdate(tokenFactory.hash(rawToken))
                .orElseThrow(EmailVerificationService::invalidToken);
        Instant now = clock.instant();
        if (token.consumedAt() != null || token.invalidatedAt() != null || !token.expiresAt().isAfter(now)) {
            throw invalidToken();
        }
        UserView user = accounts.findViewById(token.userId()).orElseThrow(EmailVerificationService::invalidToken);
        if (!"PENDING".equals(user.status()) || !tokens.consume(token.id(), now)) {
            throw invalidToken();
        }
        accounts.markEmailVerified(token.userId(), now);
        return new EmailVerificationResponse("ACTIVE", now);
    }

    /**
     * 受理重发请求。只有待验证账号会产生副作用，其他情况返回相同 ACCEPTED。
     */
    @Transactional
    public EmailVerificationResponse resend(String email) {
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        Optional<UserView> user = accounts.findViewByEmail(normalized);
        if (user.isPresent() && "PENDING".equals(user.get().status())) {
            sendVerification(user.get().id());
        }
        return ACCEPTED;
    }

    private void deliverSafely(long tokenId, String rawToken) {
        try {
            delivery.deliver(tokenId, rawToken);
        } catch (RuntimeException ex) {
            try {
                delivery.markFailed(tokenId, ex.getClass().getSimpleName() + ": " + ex.getMessage());
            } catch (RuntimeException recordFailure) {
                log.error("验证邮件失败状态也无法写入，tokenId={}", tokenId, recordFailure);
            }
        }
    }

    private static BusinessException invalidToken() {
        return new BusinessException(HttpStatus.GONE, "EMAIL_VERIFICATION_TOKEN_INVALID",
                "验证链接无效、已使用或已过期，请重新发送验证邮件");
    }
}
