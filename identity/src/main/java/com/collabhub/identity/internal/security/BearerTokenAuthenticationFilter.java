package com.collabhub.identity.internal.security;

import com.collabhub.identity.api.UserView;
import com.collabhub.identity.internal.repository.UserAccountRepository;
import com.collabhub.identity.internal.repository.UserSessionRepository;
import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.security.CurrentUser;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import static java.util.Objects.requireNonNull;

/**
 * 从 Authorization 请求头解析 Bearer access token，并识别当前用户。
 *
 * <p>过滤器只负责认证，不负责判断接口是否公开；公开路径由 SecurityConfig 统一声明。
 * 没有 Authorization 头时直接放行，让安全链决定匿名请求是否可以访问目标接口。
 * 一旦客户端显式携带了无效令牌，则立即返回 401，避免把损坏的凭证当成匿名请求。
 *
 * <p>认证异常通过 MVC 的 HandlerExceptionResolver 进入全局异常处理器，
 * 因此过滤器与 Controller 产生完全一致的 RFC 9457 错误响应。
 *
 * @date 2026-12-18 15:23
 */
@Component
public class BearerTokenAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenIssuer tokens;
    private final UserAccountRepository accounts;
    private final UserSessionRepository sessions;
    private final AccessTokenBlacklist blacklist;
    private final HandlerExceptionResolver exceptionResolver;

    public BearerTokenAuthenticationFilter(JwtTokenIssuer tokens,
                                           UserAccountRepository accounts,
                                           UserSessionRepository sessions,
                                           AccessTokenBlacklist blacklist,
                                           @Qualifier("handlerExceptionResolver")
                                           HandlerExceptionResolver exceptionResolver) {
        this.tokens = requireNonNull(tokens);
        this.accounts = requireNonNull(accounts);
        this.sessions = requireNonNull(sessions);
        this.blacklist = requireNonNull(blacklist);
        this.exceptionResolver = requireNonNull(exceptionResolver);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (!StringUtils.hasText(authorization)) {
            filterChain.doFilter(request, response);
            return;
        }

        UserView user;
        JwtTokenIssuer.AccessTokenClaims claims;
        try {
            if (!authorization.startsWith(BEARER_PREFIX)
                    || !StringUtils.hasText(authorization.substring(BEARER_PREFIX.length()))) {
                throw invalidAccessToken();
            }

            String token = authorization.substring(BEARER_PREFIX.length());
            claims = tokens.verifyAndGetClaims(token);
            if (blacklist.isRevoked(claims.jti())) {
                throw invalidAccessToken();
            }
            if (!sessions.isActive(claims.sessionId(), claims.userId(), Instant.now())) {
                throw invalidAccessToken();
            }
            user = accounts.findViewById(claims.userId()).orElseThrow(BearerTokenAuthenticationFilter::invalidAccessToken);

            // PENDING 与 ACTIVE 都能使用基础接口；封禁或注销后，即使旧 token 未过期也不能继续访问。
            if (!"PENDING".equals(user.status()) && !"ACTIVE".equals(user.status())) {
                throw invalidAccessToken();
            }
        } catch (JwtException | NumberFormatException ex) {
            SecurityContextHolder.clearContext();
            exceptionResolver.resolveException(request, response, null, invalidAccessToken());
            return;
        } catch (BusinessException ex) {
            SecurityContextHolder.clearContext();
            // 保留 503 等基础设施状态，不能把 Redis 暂时不可用误报成凭证无效。
            exceptionResolver.resolveException(request, response, null, ex);
            return;
        }

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        CurrentUser currentUser = new CurrentUser(
                user.id(), claims.sessionId(), user.email(), user.displayName(), user.status(), user.createdAt());
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(currentUser, null, List.of());
        // 登出接口需要当前 token 的 jti/exp；details 只在服务端安全上下文传播，不写进响应。
        authentication.setDetails(claims);
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        // 只捕获认证阶段的异常；下游业务异常必须继续沿原链路传播，不能在这里误转成 401。
        filterChain.doFilter(request, response);
    }

    private static BusinessException invalidAccessToken() {
        return new BusinessException(HttpStatus.UNAUTHORIZED,
                "INVALID_ACCESS_TOKEN", "访问令牌无效或已过期，请重新登录");
    }
}
