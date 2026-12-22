package com.collabhub.identity.internal.service;

import com.collabhub.identity.internal.mapper.UserSessionMapper;
import com.collabhub.identity.internal.repository.UserSessionRepository;
import com.collabhub.identity.internal.security.AccessTokenBlacklist;
import com.collabhub.identity.internal.security.JwtTokenIssuer;
import com.collabhub.platform.error.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * FR-AUTH-005 登出顺序和失败边界：Redis 先成功，数据库才允许吊销。
 *
 * @date 2026-12-22 12:20
 */
class LogoutServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T04:00:00Z");

    private final FakeBlacklist blacklist = new FakeBlacklist();
    private final FakeSessionRepository sessions = new FakeSessionRepository(blacklist);
    private final LogoutService service = new LogoutService(sessions, blacklist,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void currentLogoutWritesBlacklistBeforeRevokingCurrentSession() {
        service.logoutCurrent(7L, 11L, claims());

        assertThat(blacklist.jti).isEqualTo("token-id-1");
        assertThat(blacklist.expiresAt).isEqualTo(NOW.plusSeconds(900));
        assertThat(sessions.revokedSessionId).isEqualTo(11L);
        assertThat(sessions.revokeReason).isEqualTo("LOGOUT");
        assertThat(blacklist.events).containsExactly("redis", "database");
    }

    @Test
    void redisFailureDoesNotRevokeDatabaseSession() {
        blacklist.failure = new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                "ACCESS_TOKEN_BLACKLIST_UNAVAILABLE", "令牌吊销服务暂不可用");

        assertThatThrownBy(() -> service.logoutCurrent(7L, 11L, claims()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("ACCESS_TOKEN_BLACKLIST_UNAVAILABLE");
        assertThat(sessions.currentRevokeCount).isZero();
    }

    @Test
    void databaseFailureLeavesSafeBlacklistEntryForRetry() {
        sessions.failure = new IllegalStateException("database unavailable");

        assertThatThrownBy(() -> service.logoutCurrent(7L, 11L, claims()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(blacklist.jti).isEqualTo("token-id-1");
    }

    @Test
    void allDeviceLogoutRevokesEverySessionWithoutEnumeratingOtherTokens() {
        service.logoutAll(7L);

        assertThat(sessions.allRevokedUserId).isEqualTo(7L);
        assertThat(sessions.revokeReason).isEqualTo("LOGOUT_ALL");
        assertThat(blacklist.revokeCount).isZero();
    }

    private static JwtTokenIssuer.AccessTokenClaims claims() {
        return new JwtTokenIssuer.AccessTokenClaims(7L, 11L, "token-id-1", NOW.plusSeconds(900));
    }

    private static final class FakeBlacklist implements AccessTokenBlacklist {
        private final List<String> events = new ArrayList<>();
        private String jti;
        private Instant expiresAt;
        private RuntimeException failure;
        private int revokeCount;

        @Override
        public void revoke(String jti, Instant expiresAt) {
            revokeCount++;
            events.add("redis");
            if (failure != null) throw failure;
            this.jti = jti;
            this.expiresAt = expiresAt;
        }

        @Override
        public boolean isRevoked(String jti) {
            return false;
        }
    }

    private static final class FakeSessionRepository extends UserSessionRepository {
        private final List<String> events;
        private long revokedSessionId;
        private long allRevokedUserId;
        private String revokeReason;
        private int currentRevokeCount;
        private RuntimeException failure;

        private FakeSessionRepository(FakeBlacklist blacklist) {
            super(unusedMapper());
            this.events = blacklist.events;
        }

        @Override
        public int revokeCurrent(long sessionId, long userId, String reason, Instant now) {
            currentRevokeCount++;
            events.add("database");
            if (failure != null) throw failure;
            revokedSessionId = sessionId;
            revokeReason = reason;
            return 1;
        }

        @Override
        public int revokeAllActive(long userId, String reason, Instant now) {
            allRevokedUserId = userId;
            revokeReason = reason;
            return 2;
        }
    }
    private static UserSessionMapper unusedMapper() {
        return (UserSessionMapper) Proxy.newProxyInstance(UserSessionMapper.class.getClassLoader(),
                new Class<?>[]{UserSessionMapper.class},
                (proxy, method, args) -> { throw new UnsupportedOperationException(); });
    }
}
