package com.collabhub.identity.internal.service;

import com.collabhub.identity.api.LoginResponse;
import com.collabhub.identity.api.RefreshSessionRequest;
import com.collabhub.identity.api.UserView;
import com.collabhub.identity.internal.domain.SessionRefreshDecision;
import com.collabhub.identity.internal.domain.SessionRefreshPolicy;
import com.collabhub.identity.internal.repository.UserAccountRepository;
import com.collabhub.identity.internal.repository.UserSessionRepository;
import com.collabhub.identity.internal.security.JwtTokenIssuer;
import com.collabhub.identity.internal.security.RefreshTokenFactory;
import com.collabhub.platform.error.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

import static java.util.Objects.requireNonNull;

/**
 * FR-AUTH-004：refresh token 一次性轮换、过期检查和重放全量吊销。
 *
 * <p>正常轮换在同一事务中插入新会话并标记旧会话；重放时由 SessionRevocationService
 * 用独立事务提交全量吊销。日志只记录用户 ID，不记录令牌原文或哈希。
 *
 * @date 2026-12-18 15:53
 */
@Service
public class RefreshSessionService {

    private static final Logger log = LoggerFactory.getLogger(RefreshSessionService.class);

    private final UserAccountRepository accounts;
    private final UserSessionRepository sessions;
    private final SessionRevocationService revocation;
    private final JwtTokenIssuer jwtTokenIssuer;
    private final RefreshTokenFactory refreshTokenFactory;
    private final Duration refreshTtl;

    public RefreshSessionService(UserAccountRepository accounts,
                                 UserSessionRepository sessions,
                                 SessionRevocationService revocation,
                                 JwtTokenIssuer jwtTokenIssuer,
                                 RefreshTokenFactory refreshTokenFactory,
                                 @Value("${app.security.login.refresh-ttl:P7D}") Duration refreshTtl) {
        this.accounts = requireNonNull(accounts);
        this.sessions = requireNonNull(sessions);
        this.revocation = requireNonNull(revocation);
        this.jwtTokenIssuer = requireNonNull(jwtTokenIssuer);
        this.refreshTokenFactory = requireNonNull(refreshTokenFactory);
        this.refreshTtl = requireNonNull(refreshTtl);
    }

    /**
     * 使用 refresh token 换取新的双令牌。
     *
     * @param request 只包含客户端持有的 refresh token 原文
     * @return 与登录一致的新双令牌和用户视图
     * @throws BusinessException 无效令牌、账号不可用或检测到重放时返回 401
     */
    @Transactional
    public LoginResponse refresh(RefreshSessionRequest request) {
        String hash = RefreshTokenFactory.sha256Hex(request.refreshToken());
        UserSessionRepository.UserSessionSnapshot session = sessions.findForUpdate(hash)
                .orElseThrow(RefreshSessionService::invalidRefreshToken);
        Instant now = Instant.now();

        SessionRefreshDecision decision = SessionRefreshPolicy.evaluate(session.toRefreshState(), now);
        if (decision == SessionRefreshDecision.REPLAY) {
            revocation.revokeAll(session.userId(), "REPLAY", now);
            log.warn("检测到 refresh token 重放，已吊销用户全部会话，userId={}", session.userId());
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_REPLAY_DETECTED",
                    "检测到登录凭证被重复使用，已退出所有设备，请重新登录");
        }
        if (decision != SessionRefreshDecision.VALID) {
            throw invalidRefreshToken();
        }

        UserView user = accounts.findViewById(session.userId()).orElseThrow(RefreshSessionService::invalidRefreshToken);
        if (!"PENDING".equals(user.status()) && !"ACTIVE".equals(user.status())) {
            throw invalidRefreshToken();
        }

        RefreshTokenFactory.RefreshToken nextRefresh = refreshTokenFactory.issue();
        long nextSessionId = sessions.insert(user.id(), nextRefresh.hash(), session.ipAddress(),
                session.userAgent(), now, now.plus(refreshTtl));
        sessions.markRotated(session.id(), nextSessionId, now);

        JwtTokenIssuer.IssuedAccessToken access = jwtTokenIssuer.issue(user.id(), nextSessionId, now);
        return new LoginResponse(access.token(), nextRefresh.raw(), "Bearer",
                jwtTokenIssuer.accessTtl().toSeconds(), user);
    }

    private static BusinessException invalidRefreshToken() {
        return new BusinessException(HttpStatus.UNAUTHORIZED,
                "INVALID_REFRESH_TOKEN", "刷新令牌无效、已过期或已吊销，请重新登录");
    }
}
