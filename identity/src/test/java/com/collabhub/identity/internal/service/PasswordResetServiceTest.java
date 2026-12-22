package com.collabhub.identity.internal.service;

import com.collabhub.identity.api.PasswordResetConfirmRequest;
import com.collabhub.identity.api.PasswordResetRequest;
import com.collabhub.identity.api.PasswordResetResponse;
import com.collabhub.identity.api.UserView;
import com.collabhub.identity.internal.mapper.PasswordResetMapper;
import com.collabhub.identity.internal.mapper.UserSessionMapper;
import com.collabhub.identity.internal.repository.PasswordResetRepository;
import com.collabhub.identity.internal.repository.UserAccountRepository;
import com.collabhub.identity.internal.repository.UserSessionRepository;
import com.collabhub.identity.internal.security.PasswordResetTokenFactory;
import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.mail.MailMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * FR-AUTH-007 密码重置：防枚举、30 分钟、一次性、全会话吊销。
 *
 * @date 2026-12-22 12:20
 */
class PasswordResetServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T04:00:00Z");
    private static final Pattern TOKEN = Pattern.compile("[?&]token=([A-Za-z0-9_-]{43})");

    private final FakeAccountRepository accounts = new FakeAccountRepository();
    private final FakeResetRepository resets = new FakeResetRepository();
    private final FakeSessionRepository sessions = new FakeSessionRepository();
    private final PasswordResetTokenFactory tokenFactory = new PasswordResetTokenFactory();
    private final List<MailMessage> mail = new ArrayList<>();
    private final MutableClock clock = new MutableClock(NOW);
    private final PasswordEncoder encoder = new PasswordEncoder() {
        @Override
        public String encode(CharSequence rawPassword) {
            return "encoded:" + rawPassword;
        }

        @Override
        public boolean matches(CharSequence rawPassword, String encodedPassword) {
            return encodedPassword.equals(encode(rawPassword));
        }
    };
    private PasswordResetService service;

    @BeforeEach
    void setUp() {
        accounts.users.put("active@example.com", user(7L, "active@example.com", "ACTIVE"));
        accounts.passwords.put(7L, "encoded:OldPass1");
        service = new PasswordResetService(accounts, resets, sessions, tokenFactory, encoder,
                mail::add, "http://localhost:5173/reset-password", clock);
    }

    @Test
    void activeAccountRequestStoresOnlyHashWithThirtyMinuteExpiryAndSendsMail() {
        PasswordResetResponse response = service.request(new PasswordResetRequest(" Active@Example.com "));

        assertThat(response.status()).isEqualTo("ACCEPTED");
        assertThat(mail).hasSize(1);
        String raw = rawToken(mail.getFirst().text());
        PasswordResetRepository.PasswordResetToken token = resets.byId.get(resets.lastId);
        assertThat(token.userId()).isEqualTo(7L);
        assertThat(Duration.between(NOW, token.expiresAt())).isEqualTo(Duration.ofMinutes(30));
        assertThat(resets.hashes.getFirst()).isEqualTo(PasswordResetTokenFactory.hash(raw));
        assertThat(resets.hashes.getFirst()).isNotEqualTo(raw).hasSize(64);
    }

    @Test
    void unknownAndPendingAccountsReturnSameResponseWithoutSideEffects() {
        accounts.users.put("pending@example.com", user(8L, "pending@example.com", "PENDING"));

        PasswordResetResponse unknown = service.request(new PasswordResetRequest("unknown@example.com"));
        PasswordResetResponse pending = service.request(new PasswordResetRequest("pending@example.com"));

        assertThat(unknown.status()).isEqualTo(pending.status()).isEqualTo("ACCEPTED");
        assertThat(mail).isEmpty();
        assertThat(resets.byId).isEmpty();
    }

    @Test
    void validConfirmationUpdatesPasswordConsumesTokenAndRevokesAllSessions() {
        service.request(new PasswordResetRequest("active@example.com"));
        String raw = rawToken(mail.getFirst().text());

        service.confirm(new PasswordResetConfirmRequest(raw, "NewPass2"));

        assertThat(accounts.passwords.get(7L)).isEqualTo("encoded:NewPass2");
        assertThat(resets.byId.get(resets.lastId).consumedAt()).isEqualTo(NOW);
        assertThat(sessions.revokedUserId).isEqualTo(7L);
        assertThat(sessions.reason).isEqualTo("PASSWORD_RESET");
    }

    @Test
    void consumedTokenReplayReturns410WithoutAnotherPasswordUpdate() {
        service.request(new PasswordResetRequest("active@example.com"));
        String raw = rawToken(mail.getFirst().text());
        service.confirm(new PasswordResetConfirmRequest(raw, "NewPass2"));
        int updates = accounts.updateCount;

        assertThatThrownBy(() -> service.confirm(new PasswordResetConfirmRequest(raw, "OtherPass3")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("PASSWORD_RESET_TOKEN_INVALID");
        assertThat(accounts.updateCount).isEqualTo(updates);
        assertThat(sessions.revokeCount).isEqualTo(1);
    }

    @Test
    void requestingAgainInvalidatesPreviousToken() {
        service.request(new PasswordResetRequest("active@example.com"));
        String oldToken = rawToken(mail.getFirst().text());
        service.request(new PasswordResetRequest("active@example.com"));
        String newToken = rawToken(mail.getLast().text());

        assertThatThrownBy(() -> service.confirm(new PasswordResetConfirmRequest(oldToken, "NewPass2")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("PASSWORD_RESET_TOKEN_INVALID");
        service.confirm(new PasswordResetConfirmRequest(newToken, "NewPass2"));
        assertThat(accounts.passwords.get(7L)).isEqualTo("encoded:NewPass2");
    }

    @Test
    void expiredTokenAndWeakPasswordAreRejectedBeforePasswordChanges() {
        service.request(new PasswordResetRequest("active@example.com"));
        String expired = rawToken(mail.getFirst().text());
        clock.instant = NOW.plus(Duration.ofMinutes(31));

        assertThatThrownBy(() -> service.confirm(new PasswordResetConfirmRequest(expired, "NewPass2")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("PASSWORD_RESET_TOKEN_INVALID");

        clock.instant = NOW;
        service.request(new PasswordResetRequest("active@example.com"));
        String weak = rawToken(mail.getLast().text());
        assertThatThrownBy(() -> service.confirm(new PasswordResetConfirmRequest(weak, "onlyletters")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WEAK_PASSWORD");
        assertThat(accounts.updateCount).isZero();
        assertThat(sessions.revokeCount).isZero();
    }

    private static UserView user(long id, String email, String status) {
        return new UserView(id, email, "测试用户", status, NOW.minus(Duration.ofDays(1)));
    }

    private static String rawToken(String text) {
        Matcher matcher = TOKEN.matcher(text);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static final class MutableClock extends Clock {
        private Instant instant;
        private MutableClock(Instant instant) { this.instant = instant; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return instant; }
    }

    private static final class FakeAccountRepository extends UserAccountRepository {
        private final Map<String, UserView> users = new HashMap<>();
        private final Map<Long, String> passwords = new HashMap<>();
        private int updateCount;

        private FakeAccountRepository() { super(null, null); }

        @Override
        public Optional<UserView> findViewByEmail(String email) {
            return Optional.ofNullable(users.get(email));
        }

        @Override
        public Optional<UserView> findViewById(long id) {
            return users.values().stream().filter(item -> item.id() == id).findFirst();
        }

        @Override
        public Optional<String> findPasswordHashForUpdate(long userId) {
            return Optional.ofNullable(passwords.get(userId));
        }

        @Override
        public void updatePassword(long userId, String passwordHash, Instant now) {
            passwords.put(userId, passwordHash);
            updateCount++;
        }
    }

    private static final class FakeSessionRepository extends UserSessionRepository {
        private long revokedUserId;
        private String reason;
        private int revokeCount;

        private FakeSessionRepository() { super(unusedSessionMapper()); }

        @Override
        public int revokeAllActive(long userId, String reason, Instant now) {
            revokedUserId = userId;
            this.reason = reason;
            revokeCount++;
            return 2;
        }
    }

    private static final class FakeResetRepository extends PasswordResetRepository {
        private final Map<Long, PasswordResetToken> byId = new HashMap<>();
        private final Map<String, Long> byHash = new HashMap<>();
        private final List<String> hashes = new ArrayList<>();
        private long lastId;

        private FakeResetRepository() { super(unusedResetMapper()); }

        @Override
        public long issue(long userId, String tokenHash, Instant expiresAt, Instant now) {
            byId.values().stream().filter(item -> item.userId() == userId && item.consumedAt() == null
                    && item.invalidatedAt() == null).toList().forEach(item ->
                    byId.put(item.id(), new PasswordResetToken(item.id(), item.userId(), item.expiresAt(),
                            item.consumedAt(), now)));
            long id = ++lastId;
            byId.put(id, new PasswordResetToken(id, userId, expiresAt, null, null));
            byHash.put(tokenHash, id);
            hashes.add(tokenHash);
            return id;
        }

        @Override
        public Optional<PasswordResetToken> findByHashForUpdate(String tokenHash) {
            return Optional.ofNullable(byHash.get(tokenHash)).map(byId::get);
        }

        @Override
        public boolean consume(long id, Instant now) {
            PasswordResetToken old = byId.get(id);
            if (old == null || old.consumedAt() != null || old.invalidatedAt() != null
                    || !old.expiresAt().isAfter(now)) return false;
            byId.put(id, new PasswordResetToken(old.id(), old.userId(), old.expiresAt(), now, old.invalidatedAt()));
            return true;
        }
    }

    private static UserSessionMapper unusedSessionMapper() {
        return proxy(UserSessionMapper.class);
    }

    private static PasswordResetMapper unusedResetMapper() {
        return proxy(PasswordResetMapper.class);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> { throw new UnsupportedOperationException(); });
    }
}
