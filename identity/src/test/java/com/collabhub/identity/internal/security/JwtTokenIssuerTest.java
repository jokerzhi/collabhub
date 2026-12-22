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
 * JWT 签发与校验的单元测试。覆盖有效 access token、会话绑定、错误 issuer 和非 access 类型令牌。
 *
 * @date 2026-12-18 15:23
 */
class JwtTokenIssuerTest {

    private static final String SECRET = "test-only-secret-0123456789abcdef0123456789abcdef";
    private static final String ISSUER = "collabhub-test";

    private final JwtTokenIssuer issuer = new JwtTokenIssuer(SECRET, ISSUER, Duration.ofMinutes(15));

    @Test
    void verifiesAccessTokenAndReturnsUserAndSessionId() {
        String token = issuer.issue(42L, 7L, Instant.now()).token();

        JwtTokenIssuer.AccessTokenClaims claims = issuer.verifyAndGetClaims(token);

        assertThat(claims.userId()).isEqualTo(42L);
        assertThat(claims.sessionId()).isEqualTo(7L);
        assertThat(claims.jti()).isNotBlank();
        assertThat(claims.expiresAt()).isAfter(Instant.now());
    }

    @Test
    void rejectsTokenWhoseTypeIsNotAccess() {
        Instant now = Instant.now();
        String refreshShapedToken = Jwts.builder()
                .issuer(ISSUER)
                .subject("42")
                .claim("sid", 7L)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(900)))
                .claim("typ", "refresh")
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> issuer.verifyAndGetClaims(refreshShapedToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokenFromAnotherIssuer() {
        JwtTokenIssuer anotherIssuer = new JwtTokenIssuer(SECRET, "another-issuer", Duration.ofMinutes(15));
        String token = anotherIssuer.issue(42L, 7L, Instant.now()).token();

        assertThatThrownBy(() -> issuer.verifyAndGetClaims(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsAccessTokenWithoutSessionId() {
        Instant now = Instant.now();
        String legacyToken = Jwts.builder()
                .issuer(ISSUER)
                .subject("42")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(900)))
                .claim("typ", "access")
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> issuer.verifyAndGetClaims(legacyToken))
                .isInstanceOf(JwtException.class);
    }
}
