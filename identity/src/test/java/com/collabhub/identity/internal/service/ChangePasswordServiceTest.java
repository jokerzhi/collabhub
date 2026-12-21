package com.collabhub.identity.internal.service;

import com.collabhub.identity.api.ChangePasswordRequest;
import com.collabhub.identity.internal.repository.UserAccountRepository;
import com.collabhub.identity.internal.repository.UserSessionRepository;
import com.collabhub.platform.error.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * FR-AUTH-006 修改密码的业务规则测试。
 *
 * <p>使用真实 Argon2id 哈希器和内存持久层假实现，验证旧密码校验、凭证更新、
 * 保留当前会话及吊销其他会话，不启动 Spring 或连接数据库。
 *
 * @date 2026-12-21 13:36
 */
class ChangePasswordServiceTest {

    private static final String OLD_PASSWORD = "Passw0rd!";
    private static final String NEW_PASSWORD = "NewPassw0rd!";

    private final PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 1, 16 * 1024, 2);
    private final FakeAccountRepository accounts = new FakeAccountRepository();
    private final FakeSessionRepository sessions = new FakeSessionRepository();
    private final ChangePasswordService service = new ChangePasswordService(accounts, sessions, encoder);

    @Test
    void changesPasswordAndRevokesOnlyOtherSessions() {
        accounts.passwordHash = encoder.encode(OLD_PASSWORD);

        service.changePassword(7L, 11L, new ChangePasswordRequest(OLD_PASSWORD, NEW_PASSWORD));

        assertThat(encoder.matches(NEW_PASSWORD, accounts.passwordHash)).isTrue();
        assertThat(accounts.updatedAt).isNotNull();
        assertThat(sessions.userId).isEqualTo(7L);
        assertThat(sessions.currentSessionId).isEqualTo(11L);
        assertThat(sessions.reason).isEqualTo("PASSWORD_CHANGED");
        assertThat(sessions.revokedAt).isNotNull();
    }

    @Test
    void rejectsIncorrectCurrentPasswordWithoutChangingAnything() {
        String originalHash = encoder.encode(OLD_PASSWORD);
        accounts.passwordHash = originalHash;

        assertThatThrownBy(() -> service.changePassword(
                7L, 11L, new ChangePasswordRequest("WrongPass1!", NEW_PASSWORD)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("INVALID_CURRENT_PASSWORD");

        assertThat(accounts.passwordHash).isEqualTo(originalHash);
        assertThat(sessions.reason).isNull();
    }

    @Test
    void rejectsWeakNewPasswordBeforeReadingCredential() {
        assertThatThrownBy(() -> service.changePassword(
                7L, 11L, new ChangePasswordRequest(OLD_PASSWORD, "onlyletters")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WEAK_PASSWORD");

        assertThat(accounts.lookupCount).isZero();
        assertThat(sessions.reason).isNull();
    }

    private static final class FakeAccountRepository extends UserAccountRepository {
        private String passwordHash;
        private Instant updatedAt;
        private int lookupCount;

        private FakeAccountRepository() {
            super(null, null);
        }

        @Override
        public Optional<String> findPasswordHashForUpdate(long userId) {
            lookupCount++;
            return Optional.ofNullable(passwordHash);
        }

        @Override
        public void updatePassword(long userId, String passwordHash, Instant now) {
            this.passwordHash = passwordHash;
            this.updatedAt = now;
        }
    }

    private static final class FakeSessionRepository extends UserSessionRepository {
        private long userId;
        private long currentSessionId;
        private String reason;
        private Instant revokedAt;

        private FakeSessionRepository() {
            super((com.collabhub.identity.internal.mapper.UserSessionMapper) java.lang.reflect.Proxy.newProxyInstance(
                    com.collabhub.identity.internal.mapper.UserSessionMapper.class.getClassLoader(),
                    new Class<?>[]{com.collabhub.identity.internal.mapper.UserSessionMapper.class},
                    (proxy, method, args) -> {
                        throw new UnsupportedOperationException("单元测试不应访问数据库");
                    }));
        }

        @Override
        public int revokeOtherActive(long userId, long currentSessionId, String reason, Instant now) {
            this.userId = userId;
            this.currentSessionId = currentSessionId;
            this.reason = reason;
            this.revokedAt = now;
            return 1;
        }
    }
}
