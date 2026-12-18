package com.collabhub.identity.internal.service;

import com.collabhub.identity.internal.repository.UserSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static java.util.Objects.requireNonNull;

/**
 * 安全事件的会话吊销。
 *
 * <p>重放检测最终要向客户端抛异常，外层刷新事务因此会回滚。吊销必须使用 REQUIRES_NEW
 * 独立提交，否则“全部下线”只存在于日志里，数据库中的新会话仍然有效。
 *
 * @date 2026-12-18 15:53
 */
@Service
public class SessionRevocationService {

    private final UserSessionRepository sessions;

    public SessionRevocationService(UserSessionRepository sessions) {
        this.sessions = requireNonNull(sessions);
    }

    /** 吊销该用户所有仍有效的会话，并记录统一的安全事件原因。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int revokeAll(long userId, String reason, Instant now) {
        return sessions.revokeAllActive(userId, reason, now);
    }
}
