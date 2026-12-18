package com.collabhub.identity.internal.security;

import com.collabhub.platform.error.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;

import static java.util.Objects.requireNonNull;

/**
 * 把 Spring Security 的匿名访问失败转换为项目统一的 RFC 9457 响应。
 *
 * <p>该入口只处理「需要登录但没有凭证」；显式携带错误令牌的情况由
 * BearerTokenAuthenticationFilter 以 INVALID_ACCESS_TOKEN 返回，便于前端区分
 * 从未登录和登录状态失效。
 *
 * @date 2026-12-18 15:23
 */
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final HandlerExceptionResolver exceptionResolver;

    public RestAuthenticationEntryPoint(
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
        this.exceptionResolver = requireNonNull(exceptionResolver);
    }

    @Override
    public void commence(HttpServletRequest request,
                         HttpServletResponse response,
                         AuthenticationException authException) {
        exceptionResolver.resolveException(request, response, null,
                new BusinessException(HttpStatus.UNAUTHORIZED,
                        "AUTHENTICATION_REQUIRED", "请先登录"));
    }
}
