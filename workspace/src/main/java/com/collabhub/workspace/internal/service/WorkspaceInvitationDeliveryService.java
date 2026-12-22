package com.collabhub.workspace.internal.service;

import com.collabhub.platform.mail.MailGateway;
import com.collabhub.platform.mail.MailMessage;
import com.collabhub.workspace.internal.repository.WorkspaceInvitationRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static java.util.Objects.requireNonNull;

/**
 * 空间邀请邮件投递及失败撤销。
 *
 * <p>两个公开方法都使用独立事务，因为调用发生在邀请主事务 afterCommit：
 * 不能复用已经提交、但资源尚未完全清理的原连接。原始令牌只用于邮件正文，不落库或写日志。
 *
 * @date 2026-12-22 11:15
 */
@Service
public class WorkspaceInvitationDeliveryService {

    private final WorkspaceInvitationRepository invitations;
    private final MailGateway mailGateway;
    private final String invitationUrl;

    public WorkspaceInvitationDeliveryService(WorkspaceInvitationRepository invitations,
                                              MailGateway mailGateway,
                                              @Value("${app.mail.invitation-url}") String invitationUrl) {
        this.invitations = requireNonNull(invitations);
        this.mailGateway = requireNonNull(mailGateway);
        this.invitationUrl = requireNonNull(invitationUrl);
    }

    /**
     * 向受邀邮箱发送一次性链接。
     *
     * @param invitationId 仅用于调用方排障，不进入邮件
     * @param email 已规范化的受邀邮箱
     * @param rawToken 原始令牌，只拼入邮件链接
     * @throws RuntimeException SMTP 失败时原样抛出，由调用方撤销邀请
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deliver(long invitationId, String email, String rawToken) {
        String separator = invitationUrl.contains("?") ? "&" : "?";
        String link = invitationUrl + separator + "token=" + rawToken;
        String text = """
                你好：

                你已被邀请加入 CollabHub 工作空间。请在 7 天内打开以下链接：
                %s

                接受前请使用该邮箱注册并完成邮箱验证。链接只能使用一次；如果这不是你的操作，请忽略本邮件。
                """.formatted(link);
        mailGateway.send(new MailMessage(email, "CollabHub 空间邀请", text));
    }

    /**
     * 独立事务撤销投递失败的邀请，使相同邮箱的下一次邀请能够重新签发。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void revokeFailedDelivery(long invitationId, Instant now) {
        invitations.revoke(invitationId, now);
    }
}
