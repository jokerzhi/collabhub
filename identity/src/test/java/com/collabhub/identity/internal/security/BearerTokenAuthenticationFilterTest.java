package com.collabhub.identity.internal.security;

import com.collabhub.identity.api.UserView;
import com.collabhub.identity.internal.repository.UserAccountRepository;
import com.collabhub.identity.internal.repository.UserSessionRepository;
import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.security.CurrentUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bearer 认证过滤器的单元测试。使用真实 JWT 和轻量持久层假实现，
 * 覆盖匿名请求、有效令牌、已吊销会话、无效令牌、用户已删除及上下文清理。
 *
 * @date 2026-12-18 15:23
 */
class BearerTokenAuthenticationFilterTest {

    private static final String SECRET = "test-only-secret-0123456789abcdef0123456789abcdef";

    private final JwtTokenIssuer tokens = new JwtTokenIssuer(SECRET, "collabhub-test", Duration.ofMinutes(15));
    private final FakeAccountRepository accounts = new FakeAccountRepository();
    private final FakeSessionRepository sessions = new FakeSessionRepository();
    private final FakeBlacklist blacklist = new FakeBlacklist();
    private final AtomicReference<Exception> resolvedException = new AtomicReference<>();
    private final HandlerExceptionResolver exceptionResolver = (request, response, handler, ex) -> {
        resolvedException.set(ex);
        return null;
    };
    private final BearerTokenAuthenticationFilter filter =
            new BearerTokenAuthenticationFilter(tokens, accounts, sessions, blacklist, exceptionResolver);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatesCurrentUserWithValidAccessToken() throws Exception {
        UserView user = new UserView(7L, "user@example.com", "测试用户", "PENDING", Instant.now());
        accounts.user = Optional.of(user);
        String token = tokens.issue(7L, 99L, Instant.now()).token();
        MockHttpServletRequest request = requestWithHeader("Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal())
                .isEqualTo(new CurrentUser(user.id(), 99L, user.email(), user.displayName(),
                        user.status(), user.createdAt()));
        assertThat(SecurityContextHolder.getContext().getAuthentication().isAuthenticated()).isTrue();
    }

    @Test
    void rejectsAccessTokenWhoseSessionHasBeenRevoked() throws Exception {
        UserView user = new UserView(7L, "user@example.com", "测试用户", "PENDING", Instant.now());
        accounts.user = Optional.of(user);
        sessions.active = false;
        String token = tokens.issue(7L, 99L, Instant.now()).token();
        MockHttpServletRequest request = requestWithHeader("Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(resolvedException.get())
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("INVALID_ACCESS_TOKEN");
    }

    @Test
    void continuesWithoutAuthenticationWhenAuthorizationHeaderIsMissing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(accounts.lookupCount).isZero();
    }

    @Test
    void resolvesInvalidTokenAsUnauthorizedAndStopsTheChain() throws Exception {
        MockHttpServletRequest request = requestWithHeader("Bearer bad-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(resolvedException.get())
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("INVALID_ACCESS_TOKEN");
    }

    @Test
    void rejectsTokenWhenUserNoLongerExists() throws Exception {
        String token = tokens.issue(8L, 100L, Instant.now()).token();
        MockHttpServletRequest request = requestWithHeader("Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(accounts.lookupCount).isEqualTo(1);
        assertThat(resolvedException.get())
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("INVALID_ACCESS_TOKEN");
    }

    @Test
    void rejectsBlacklistedAccessTokenBeforeLookingUpSession() throws Exception {
        String token = tokens.issue(7L, 99L, Instant.now()).token();
        String jti = tokens.verifyAndGetClaims(token).jti();
        blacklist.revoked.add(jti);
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(requestWithHeader("Bearer " + token), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(resolvedException.get())
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("INVALID_ACCESS_TOKEN");
    }
    @Test
    void preserves503WhenBlacklistInfrastructureIsUnavailable() throws Exception {
        String token = tokens.issue(7L, 99L, Instant.now()).token();
        blacklist.failure = new BusinessException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "ACCESS_TOKEN_BLACKLIST_UNAVAILABLE", "令牌吊销服务暂不可用");
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(requestWithHeader("Bearer " + token), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(resolvedException.get())
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    assertThat(((BusinessException) ex).getStatus())
                            .isEqualTo(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(((BusinessException) ex).getCode()).isEqualTo("ACCESS_TOKEN_BLACKLIST_UNAVAILABLE");
                });
    }
    private static MockHttpServletRequest requestWithHeader(String value) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, value);
        return request;
    }

    private static final class FakeAccountRepository extends UserAccountRepository {
        private Optional<UserView> user = Optional.empty();
        private int lookupCount;

        private FakeAccountRepository() {
            super(null, null);
        }

        @Override
        public Optional<UserView> findViewById(long id) {
            lookupCount++;
            return user;
        }
    }

    private static final class FakeBlacklist implements AccessTokenBlacklist {
        private final java.util.Set<String> revoked = new java.util.HashSet<>();
        private RuntimeException failure;

        @Override
        public void revoke(String jti, Instant expiresAt) {
            revoked.add(jti);
        }

        @Override
        public boolean isRevoked(String jti) {
            if (failure != null) throw failure;
            return revoked.contains(jti);
        }
    }
    private static final class FakeSessionRepository extends UserSessionRepository {
        private boolean active = true;

        private FakeSessionRepository() {
            super((com.collabhub.identity.internal.mapper.UserSessionMapper) java.lang.reflect.Proxy.newProxyInstance(
                    com.collabhub.identity.internal.mapper.UserSessionMapper.class.getClassLoader(),
                    new Class<?>[]{com.collabhub.identity.internal.mapper.UserSessionMapper.class},
                    (proxy, method, args) -> {
                        throw new UnsupportedOperationException("单元测试不应访问数据库");
                    }));
        }

        @Override
        public boolean isActive(long sessionId, long userId, Instant now) {
            return active;
        }
    }
}
