package com.collabhub.identity.internal.service;

import com.collabhub.identity.api.UserView;
import com.collabhub.identity.internal.repository.EmailVerificationRepository;
import com.collabhub.identity.internal.repository.UserAccountRepository;
import com.collabhub.platform.mail.MailGateway;
import com.collabhub.platform.mail.MailMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

import static java.util.Objects.requireNonNull;

/**
 * 邮箱验证邮件的独立事务投递。
 *
 * <p>注册事务提交后由此类发送邮件。SMTP 失败通过独立事务记录 FAILED，
 * 不会回滚已创建账号，也不会把原始令牌写进数据库或日志。
 * 本类不判断令牌是否有效，也不修改用户状态。
 *
 * @date 2026-12-22 08:18
 */
@Service
public class EmailVerificationDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(EmailVerificationDeliveryService.class);

    private final EmailVerificationRepository tokens;
    private final UserAccountRepository accounts;
    private final MailGateway mailGateway;
    private final String verificationUrl;
    private final Clock clock;

    public EmailVerificationDeliveryService(EmailVerificationRepository tokens,
                                            UserAccountRepository accounts,
                                            MailGateway mailGateway,
                                            @Value("${app.mail.verification-url}") String verificationUrl,
                                            Clock clock) {
        this.tokens = requireNonNull(tokens);
        this.accounts = requireNonNull(accounts);
        this.mailGateway = requireNonNull(mailGateway);
        this.verificationUrl = requireNonNull(verificationUrl);
        this.clock = requireNonNull(clock);
    }

    /**
     * 在新事务中投递邮件并标记 SENT；异常交给调用方记录失败，原始令牌不进入异常信息。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deliver(long tokenId, String rawToken) {
        EmailVerificationRepository.EmailVerificationToken token = tokens.findById(tokenId)
                .orElseThrow(() -> new IllegalStateException("验证邮件记录不存在，tokenId=" + tokenId));
        UserView user = accounts.findViewById(token.userId())
                .orElseThrow(() -> new IllegalStateException("验证邮件对应账号不存在，userId=" + token.userId()));
        String separator = verificationUrl.contains("?") ? "&" : "?";
        String link = verificationUrl + separator + "token=" + rawToken;
        String text = """
                你好，%s：

                请在 24 小时内打开以下链接完成 CollabHub 邮箱验证：
                %s

                链接只能使用一次。如果这不是你的操作，请忽略本邮件。
                """.formatted(user.displayName(), link);
        mailGateway.send(new MailMessage(user.email(), "CollabHub 邮箱验证", text));
        tokens.markDeliverySent(tokenId, clock.instant());
    }

    /** SMTP 失败独立落库，后续重发能够识别并替换这条失败记录。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(long tokenId, String error) {
        Instant now = clock.instant();
        tokens.markDeliveryFailed(tokenId, error, now);
        log.warn("验证邮件投递失败，已保留可重试记录，tokenId={}, error={}", tokenId, error);
    }
}
