package com.collabhub.identity.internal.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * refresh token 刷新规则的单元测试。覆盖有效、到期、正常吊销和已轮换令牌重放。
 *
 * @date 2026-12-18 15:53
 */
class SessionRefreshPolicyTest {

    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");

    @Test
    void acceptsUnrevokedTokenThatExpiresInTheFuture() {
        SessionRefreshState state = new SessionRefreshState(NOW.plusSeconds(60), null, null, null);

        assertThat(SessionRefreshPolicy.evaluate(state, NOW))
                .isEqualTo(SessionRefreshDecision.VALID);
    }

    @Test
    void rejectsTokenAtItsExactExpirationTime() {
        SessionRefreshState state = new SessionRefreshState(NOW, null, null, null);

        assertThat(SessionRefreshPolicy.evaluate(state, NOW))
                .isEqualTo(SessionRefreshDecision.INVALID);
    }

    @Test
    void treatsRotatedTokenAsReplay() {
        SessionRefreshState state = new SessionRefreshState(
                NOW.plusSeconds(60), NOW.minusSeconds(10), "ROTATED", 2L);

        assertThat(SessionRefreshPolicy.evaluate(state, NOW))
                .isEqualTo(SessionRefreshDecision.REPLAY);
    }

    @Test
    void rejectsNormallyRevokedTokenWithoutCallingItReplay() {
        SessionRefreshState state = new SessionRefreshState(
                NOW.plusSeconds(60), NOW.minusSeconds(10), "LOGOUT", null);

        assertThat(SessionRefreshPolicy.evaluate(state, NOW))
                .isEqualTo(SessionRefreshDecision.INVALID);
    }
}
