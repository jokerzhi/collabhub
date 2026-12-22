package com.collabhub.workspace.internal.service;

import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.identity.IdentityPort;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.AcceptInvitationRequest;
import com.collabhub.workspace.api.InviteMemberRequest;
import com.collabhub.workspace.api.WorkspaceInvitationView;
import com.collabhub.workspace.api.WorkspaceMemberView;
import com.collabhub.workspace.internal.repository.WorkspaceInvitationRepository;
import com.collabhub.workspace.internal.repository.WorkspaceInvitationRepository.WorkspaceInvitationSnapshot;
import com.collabhub.workspace.internal.repository.WorkspaceRepository;
import com.collabhub.workspace.internal.security.WorkspaceInvitationTokenFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * FR-WS-003 空间邀请：创建、去重、邮件投递和一次性接受。
 *
 * <p>创建邀请和成员写入共享空间根锁；接受时先锁邀请再锁空间，消费令牌与恢复成员在同一事务。
 * 原始令牌只进入邮件正文。SMTP 在提交后调用，失败会撤销邀请以允许重试，不回滚已提交事务。
 * 本类不处理身份表、HTTP 参数校验或所有权转让。
 *
 * @date 2026-12-22 11:15
 */
@Service
public class WorkspaceInvitationService {

    private static final Logger log = LoggerFactory.getLogger(WorkspaceInvitationService.class);
    private static final Duration INVITATION_TTL = Duration.ofDays(7);

    private final WorkspaceRepository workspaces;
    private final WorkspaceInvitationRepository invitations;
    private final IdentityPort identity;
    private final WorkspaceInvitationTokenFactory tokenFactory;
    private final WorkspaceInvitationDeliveryService delivery;

    public WorkspaceInvitationService(WorkspaceRepository workspaces,
                                      WorkspaceInvitationRepository invitations,
                                      IdentityPort identity,
                                      WorkspaceInvitationTokenFactory tokenFactory,
                                      WorkspaceInvitationDeliveryService delivery) {
        this.workspaces = requireNonNull(workspaces);
        this.invitations = requireNonNull(invitations);
        this.identity = requireNonNull(identity);
        this.tokenFactory = requireNonNull(tokenFactory);
        this.delivery = requireNonNull(delivery);
    }

    /**
     * 创建或返回有效重复邀请。
     * 受邀邮箱无需提前注册，但邀请者必须是当前空间中已验证邮箱的 OWNER / ADMIN。
     *
     * @param inviterId 当前认证用户 ID
     * @param request 受邀邮箱和接受后角色
     * @return 邀请视图及是否新创建；重复邀请不写库、不发信
     * @throws BusinessException 未验证、角色不足或空间不可访问时抛出；新邀请会写库并在提交后发信
     */
    @Transactional
    public InvitationResult invite(long inviterId, InviteMemberRequest request) {
        WorkspaceContext context = WorkspaceContextHolder.require();
        if (!identity.isVerified(inviterId)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "EMAIL_VERIFICATION_REQUIRED",
                    "请先完成本人邮箱验证，再邀请其他成员");
        }
        if (!workspaces.lockActiveById(context.workspaceId())) {
            throw workspaceNotFound();
        }
        // 过滤器中的角色可能在等待空间锁期间已被修改，写操作必须以锁内读到的角色为准。
        WorkspaceMemberView inviter = workspaces.findActiveMemberForUpdate(context.workspaceId(), inviterId)
                .orElseThrow(WorkspaceInvitationService::workspaceNotFound);
        requireInviter(inviter.role());

        String email = request.email().trim().toLowerCase(Locale.ROOT);
        Instant now = Instant.now();
        Optional<WorkspaceInvitationSnapshot> existing = invitations.findPending(context.workspaceId(), email, now);
        if (existing.isPresent()) {
            return new InvitationResult(toView(existing.get()), false);
        }

        WorkspaceInvitationTokenFactory.IssuedToken issued = tokenFactory.issue();
        WorkspaceInvitationSnapshot invitation = invitations.insert(context.workspaceId(), email, request.role(),
                issued.tokenHash(), inviterId, now.plus(INVITATION_TTL), now);
        sendAfterCommit(invitation.id(), email, issued.rawToken());
        return new InvitationResult(toView(invitation), true);
    }

    /**
     * 接受邀请并创建或恢复成员记录。目标空间由令牌决定，不接受客户端传入的 workspaceId。
     *
     * @param currentUserId 当前认证用户，必须是邀请邮箱对应的 ACTIVE 账号
     * @param request 邮件中的原始一次性令牌
     * @return 新建或恢复后的空间成员视图
     * @throws BusinessException 令牌无效、邮箱未验证或不匹配、已是成员时抛出；成功时消费令牌并写成员
     */
    @Transactional
    public WorkspaceMemberView accept(long currentUserId, AcceptInvitationRequest request) {
        WorkspaceInvitationSnapshot invitation = invitations
                .findByHashForUpdate(WorkspaceInvitationTokenFactory.hash(request.token()))
                .orElseThrow(WorkspaceInvitationService::invalidInvitation);
        Instant now = Instant.now();
        if (invitation.acceptedAt() != null || invitation.revokedAt() != null || !invitation.expiresAt().isAfter(now)
                || !workspaces.lockActiveById(invitation.workspaceId())) {
            throw invalidInvitation();
        }

        Long verifiedUserId = identity.findVerifiedUserId(invitation.email())
                .orElseThrow(() -> new BusinessException(HttpStatus.FORBIDDEN, "EMAIL_VERIFICATION_REQUIRED",
                        "请先注册并完成邀请邮箱的验证"));
        if (verifiedUserId != currentUserId) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "INVITATION_EMAIL_MISMATCH",
                    "当前账号与邀请邮箱不一致");
        }
        if (workspaces.findActiveMemberForUpdate(invitation.workspaceId(), currentUserId).isPresent()) {
            throw new BusinessException(HttpStatus.CONFLICT, "WORKSPACE_MEMBER_ALREADY_EXISTS",
                    "当前用户已经是该空间成员");
        }
        if (!invitations.consume(invitation.id(), now)) {
            throw invalidInvitation();
        }
        return workspaces.upsertMember(invitation.workspaceId(), currentUserId, invitation.role(), now);
    }

    private void sendAfterCommit(long invitationId, String email, String rawToken) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deliverSafely(invitationId, email, rawToken);
                }
            });
        } else {
            deliverSafely(invitationId, email, rawToken);
        }
    }

    private void deliverSafely(long invitationId, String email, String rawToken) {
        try {
            delivery.deliver(invitationId, email, rawToken);
        } catch (RuntimeException ex) {
            // afterCommit 中原事务已经提交；撤销必须通过 REQUIRES_NEW 使用独立事务。
            try {
                delivery.revokeFailedDelivery(invitationId, Instant.now());
            } catch (RuntimeException revokeFailure) {
                log.error("邀请邮件失败后撤销记录也失败，invitationId={}", invitationId, revokeFailure);
            }
            log.warn("空间邀请邮件投递失败，邀请已撤销并可重试，invitationId={}, errorType={}",
                    invitationId, ex.getClass().getSimpleName());
        }
    }
    private static WorkspaceInvitationView toView(WorkspaceInvitationSnapshot invitation) {
        return new WorkspaceInvitationView(invitation.id(), invitation.workspaceId(), invitation.email(),
                invitation.role(), "PENDING", invitation.expiresAt(), invitation.createdAt());
    }

    private static void requireInviter(String role) {
        if (!"OWNER".equals(role) && !"ADMIN".equals(role)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "WORKSPACE_INVITATION_FORBIDDEN",
                    "只有空间 OWNER 或 ADMIN 可以邀请成员");
        }
    }

    private static BusinessException workspaceNotFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "WORKSPACE_NOT_FOUND", "空间不存在或不可访问");
    }

    private static BusinessException invalidInvitation() {
        return new BusinessException(HttpStatus.GONE, "WORKSPACE_INVITATION_INVALID",
                "邀请链接无效、已使用、已撤销或已过期");
    }

    /** created=false 告诉 Controller 返回 200 而不是 201，且本次没有重复发信。 */
    public record InvitationResult(WorkspaceInvitationView invitation, boolean created) {
    }
}
