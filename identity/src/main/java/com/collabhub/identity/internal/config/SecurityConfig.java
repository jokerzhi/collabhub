package com.collabhub.identity.internal.config;

import com.collabhub.identity.internal.security.BearerTokenAuthenticationFilter;
import com.collabhub.identity.internal.security.RestAuthenticationEntryPoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.config.Customizer;

/**
 * CollabHub 的 HTTP 安全边界。
 *
 * <p>所有会话都由客户端持有 Bearer token，服务端不创建 HTTP Session，因此关闭 CSRF、
 * 表单登录和 Basic 登录。注册、登录、邮箱验证、密码重置、系统信息与健康检查保持公开，其余接口默认认证。
 * 后续新增公开接口时必须在这里显式列出，避免路径变化后意外放开业务数据。
 *
 * @date 2026-12-18 15:23
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   BearerTokenAuthenticationFilter bearerFilter,
                                                   RestAuthenticationEntryPoint entryPoint) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPoint))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/identity/users", "/api/v1/identity/sessions",
                                "/api/v1/identity/sessions/refresh",
                                "/api/v1/identity/email-verification/confirm",
                                "/api/v1/identity/email-verification/resend",
                                "/api/v1/identity/password-reset/requests",
                                "/api/v1/identity/password-reset/confirm").permitAll()
                        .requestMatchers("/api/v1/system/info", "/actuator/health/**").permitAll()
                        .anyRequest().authenticated())
                .addFilterBefore(bearerFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
