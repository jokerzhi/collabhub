package com.collabhub.identity.internal.security;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JWT 签发与校验的单元测试。覆盖有效 access token、错误 issuer 和非 access 类型令牌。
 *
 * @date 2026-12-18 15:23
 */
class JwtTokenIssuerTest {

    private static final String SECRET = "test-only-secret-0123456789abcdef0123456789abcdef";
    private static final String ISSUER = "collabhub-test";

    private final JwtTokenIssuer issuer = new JwtTokenIssuer(SECRET, ISSUER, Duration.ofMinutes(15));

    @Test
    void verifiesAccessTokenAndReturnsUserId() {
        String token = issuer.issue(42L, Instant.now()).token();

        assertThat(issuer.verifyAndGetUserId(token)).isEqualTo(42L);
    }

    @Test
    void rejectsTokenWhoseTypeIsNotAccess() {
        Instant now = Instant.now();
        String refreshShapedToken = Jwts.builder()
                .issuer(ISSUER)
                .subject("42")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(900)))
                .claim("typ", "refresh")
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> issuer.verifyAndGetUserId(refreshShapedToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokenFromAnotherIssuer() {
        JwtTokenIssuer anotherIssuer = new JwtTokenIssuer(SECRET, "another-issuer", Duration.ofMinutes(15));
        String token = anotherIssuer.issue(42L, Instant.now()).token();

        assertThatThrownBy(() -> issuer.verifyAndGetUserId(token))
                .isInstanceOf(JwtException.class);
    }
}
