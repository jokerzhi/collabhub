package com.collabhub.identity.internal.service;

import com.collabhub.identity.api.EmailVerificationResponse;
import com.collabhub.identity.api.UserView;
import com.collabhub.identity.internal.mapper.EmailVerificationMapper;
import com.collabhub.identity.internal.repository.EmailVerificationRepository;
import com.collabhub.identity.internal.repository.UserAccountRepository;
import com.collabhub.identity.internal.security.EmailVerificationTokenFactory;
import com.collabhub.platform.error.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * FR-AUTH-002 邮箱验证业务规则测试。
 *
 * <p>用固定时钟和内存持久层假实现隔离 SMTP 与 MySQL，专注验证令牌寿命、一次性消费、
 * 重发语义和邮件失败后的可重试状态，不启动 Spring，也不依赖 JDK 动态代理 attach。
 *
 * @date 2026-12-22 08:13
 */
class EmailVerificationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T00:00:00Z");
    private static final UserView PENDING = new UserView(
            7L, "user@example.com", "User", "PENDING", NOW.minusSeconds(60));

    private FakeAccountRepository accounts;
    private FakeTokenRepository tokens;
    private FakeDeliveryService delivery;
    private EmailVerificationTokenFactory tokenFactory;
    private EmailVerificationService service;

    @BeforeEach
    void setUp() {
        accounts = new FakeAccountRepository();
        tokens = new FakeTokenRepository();
        delivery = new FakeDeliveryService();
        tokenFactory = new EmailVerificationTokenFactory();
        service = new EmailVerificationService(accounts, tokens, tokenFactory, delivery,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void issues256BitTokenAndStoresOnlyHashWith24HourExpiry() {
        accounts.byId = PENDING;

        service.sendVerification(7L);

        assertThat(delivery.tokenId).isEqualTo(19L);
        assertThat(delivery.rawToken).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(tokens.userId).isEqualTo(7L);
        assertThat(tokens.tokenHash).isEqualTo(tokenFactory.hash(delivery.rawToken))
                .hasSize(64)
                .isNotEqualTo(delivery.rawToken);
        assertThat(tokens.expiresAt).isEqualTo(NOW.plusSeconds(24 * 60 * 60));
        assertThat(tokens.issuedAt).isEqualTo(NOW);
    }

    @Test
    void confirmConsumesTokenAndActivatesPendingUser() {
        String raw = tokenFactory.issue().rawToken();
        tokens.token = token(null, null);
        accounts.byId = PENDING;

        EmailVerificationResponse response = service.confirm(raw);

        assertThat(response.status()).isEqualTo("ACTIVE");
        assertThat(response.emailVerifiedAt()).isEqualTo(NOW);
        assertThat(tokens.consumedAt).isEqualTo(NOW);
        assertThat(accounts.verifiedAt).isEqualTo(NOW);
    }

    @Test
    void rejectsExpiredTokenWithoutChangingAccount() {
        String raw = tokenFactory.issue().rawToken();
        tokens.token = new EmailVerificationRepository.EmailVerificationToken(
                19L, 7L, NOW.minusSeconds(1), null, null);
        accounts.byId = PENDING;

        assertInvalidToken(raw);

        assertThat(tokens.consumedAt).isNull();
        assertThat(accounts.verifiedAt).isNull();
    }

    @Test
    void rejectsConsumedTokenReplay() {
        String raw = tokenFactory.issue().rawToken();
        tokens.token = token(NOW.minusSeconds(1), null);

        assertInvalidToken(raw);
    }

    @Test
    void rejectsTokenInvalidatedByResend() {
        String raw = tokenFactory.issue().rawToken();
        tokens.token = token(null, NOW.minusSeconds(1));

        assertInvalidToken(raw);
    }

    @Test
    void resendUnknownAndVerifiedAccountsReturnsSameResponseWithoutSending() {
        UserView active = new UserView(8L, "active@example.com", "Active", "ACTIVE", NOW);
        accounts.byEmail.put("active@example.com", active);

        EmailVerificationResponse unknown = service.resend(" Unknown@Example.com ");
        EmailVerificationResponse verified = service.resend("ACTIVE@example.com");

        assertThat(unknown).isEqualTo(verified);
        assertThat(unknown.status()).isEqualTo("ACCEPTED");
        assertThat(unknown.emailVerifiedAt()).isNull();
        assertThat(tokens.issueCount).isZero();
        assertThat(delivery.deliverCount).isZero();
    }

    @Test
    void mailFailureIsRecordedAndDoesNotEscapeRegistrationFlow() {
        accounts.byId = PENDING;
        delivery.failure = new IllegalStateException("SMTP unavailable");

        assertThatCode(() -> service.sendVerification(7L)).doesNotThrowAnyException();

        assertThat(delivery.failedTokenId).isEqualTo(19L);
        assertThat(delivery.failedError).contains("SMTP unavailable");
    }

    private EmailVerificationRepository.EmailVerificationToken token(Instant consumedAt, Instant invalidatedAt) {
        return new EmailVerificationRepository.EmailVerificationToken(
                19L, 7L, NOW.plusSeconds(3600), consumedAt, invalidatedAt);
    }

    private void assertInvalidToken(String raw) {
        assertThatThrownBy(() -> service.confirm(raw))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.GONE);
                    assertThat(ex.getCode()).isEqualTo("EMAIL_VERIFICATION_TOKEN_INVALID");
                });
    }

    private static final class FakeAccountRepository extends UserAccountRepository {
        private UserView byId;
        private final Map<String, UserView> byEmail = new HashMap<>();
        private Instant verifiedAt;

        private FakeAccountRepository() {
            super(null, null);
        }

        @Override
        public Optional<UserView> findViewById(long id) {
            return Optional.ofNullable(byId);
        }

        @Override
        public Optional<UserView> findViewByEmail(String email) {
            return Optional.ofNullable(byEmail.get(email));
        }

        @Override
        public void markEmailVerified(long userId, Instant now) {
            verifiedAt = now;
        }
    }

    private static final class FakeTokenRepository extends EmailVerificationRepository {
        private long userId;
        private String tokenHash;
        private Instant expiresAt;
        private Instant issuedAt;
        private int issueCount;
        private EmailVerificationToken token;
        private Instant consumedAt;

        private FakeTokenRepository() {
            super(unusedMapper());
        }

        @Override
        public long issue(long userId, String tokenHash, Instant expiresAt, Instant now) {
            this.userId = userId;
            this.tokenHash = tokenHash;
            this.expiresAt = expiresAt;
            this.issuedAt = now;
            issueCount++;
            return 19L;
        }

        @Override
        public Optional<EmailVerificationToken> findByHashForUpdate(String tokenHash) {
            return Optional.ofNullable(token);
        }

        @Override
        public boolean consume(long id, Instant now) {
            consumedAt = now;
            return true;
        }
    }

    private static final class FakeDeliveryService extends EmailVerificationDeliveryService {
        private long tokenId;
        private String rawToken;
        private int deliverCount;
        private RuntimeException failure;
        private long failedTokenId;
        private String failedError;

        private FakeDeliveryService() {
            super(new EmailVerificationRepository(unusedMapper()), new UserAccountRepository(null, null),
                    message -> { }, "http://localhost/verify", Clock.fixed(NOW, ZoneOffset.UTC));
        }

        @Override
        public void deliver(long tokenId, String rawToken) {
            this.tokenId = tokenId;
            this.rawToken = rawToken;
            deliverCount++;
            if (failure != null) {
                throw failure;
            }
        }

        @Override
        public void markFailed(long tokenId, String error) {
            failedTokenId = tokenId;
            failedError = error;
        }
    }

    private static EmailVerificationMapper unusedMapper() {
        return (EmailVerificationMapper) Proxy.newProxyInstance(
                EmailVerificationMapper.class.getClassLoader(),
                new Class<?>[]{EmailVerificationMapper.class},
                (proxy, method, args) -> {
                    throw new UnsupportedOperationException("单元测试不应访问数据库");
                });
    }
}
