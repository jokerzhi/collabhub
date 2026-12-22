package com.collabhub.workspace.internal.service;

import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.TransferOwnershipRequest;
import com.collabhub.workspace.api.UpdateWorkspaceMemberRequest;
import com.collabhub.workspace.api.WorkspaceMemberView;
import com.collabhub.workspace.api.WorkspaceView;
import com.collabhub.workspace.internal.repository.WorkspaceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static java.util.Objects.requireNonNull;

/**
 * FR-WS-004 / FR-WS-005 空间成员角色、移除和所有权转让。
 * 所有写入先锁空间根记录，再读取操作者和目标成员，避免使用等待锁之前的过期角色。
 * 本类不处理项目成员，也不负责邀请令牌和邮件。
 *
 * @date 2026-12-22 11:15
 */
@Service
public class WorkspaceMemberService {

    private final WorkspaceRepository workspaces;

    public WorkspaceMemberService(WorkspaceRepository workspaces) {
        this.workspaces = requireNonNull(workspaces);
    }

    /**
     * 修改一位有效空间成员的角色。
     *
     * @param actorId 当前认证用户，锁内必须仍是 OWNER / ADMIN
     * @param rawTargetUserId 目标用户 ID，必须为正整数
     * @param request 新角色，只允许 ADMIN / MEMBER / GUEST
     * @return 修改后的成员视图
     * @throws BusinessException 无管理权限、目标不存在或目标为 OWNER 时抛出；成功时写库
     */
    @Transactional
    public WorkspaceMemberView changeRole(long actorId, String rawTargetUserId, UpdateWorkspaceMemberRequest request) {
        WorkspaceContext context = WorkspaceContextHolder.require();
        long targetUserId = parseMemberId(rawTargetUserId);
        WorkspaceMemberView actor = lockAndFindActor(context.workspaceId(), actorId);
        requireManager(actor.role());
        WorkspaceMemberView target = findTarget(context.workspaceId(), targetUserId);
        if ("OWNER".equals(target.role())) {
            throw new BusinessException(HttpStatus.CONFLICT, "OWNER_ROLE_TRANSFER_REQUIRED",
                    "OWNER 的角色只能通过所有权转让变更");
        }
        return workspaces.updateMemberRole(context.workspaceId(), targetUserId, request.role(), Instant.now())
                .orElseThrow(WorkspaceMemberService::memberNotFound);
    }

    /**
     * 软删除一位非 OWNER 成员，使其后续空间上下文校验立即失效。
     *
     * @param actorId 当前认证用户，锁内必须仍是 OWNER / ADMIN
     * @param rawTargetUserId 要移除的用户 ID
     * @throws BusinessException 无权限、目标不存在或目标为 OWNER 时抛出；成功时写库
     */
    @Transactional
    public void remove(long actorId, String rawTargetUserId) {
        WorkspaceContext context = WorkspaceContextHolder.require();
        long targetUserId = parseMemberId(rawTargetUserId);
        WorkspaceMemberView actor = lockAndFindActor(context.workspaceId(), actorId);
        requireManager(actor.role());
        WorkspaceMemberView target = findTarget(context.workspaceId(), targetUserId);
        if ("OWNER".equals(target.role())) {
            throw new BusinessException(HttpStatus.CONFLICT, "WORKSPACE_OWNER_REMOVAL_FORBIDDEN",
                    "不能移除 OWNER，请先转让空间所有权");
        }
        if (workspaces.softDeleteMember(context.workspaceId(), targetUserId, Instant.now()) != 1) {
            throw memberNotFound();
        }
    }

    /**
     * 将当前 OWNER 降为 ADMIN，并把目标有效成员提升为 OWNER。
     * 两次更新处于同一事务和空间锁内，任一步失败都会回滚，不出现零个或多个 OWNER。
     *
     * @param actorId 当前认证用户，锁内必须仍是 OWNER
     * @param request 指定同一空间内另一位有效成员
     * @return 原所有者的最新空间视图，角色为 ADMIN
     * @throws BusinessException 非 OWNER、自我转让或目标无效时抛出；成功时更新两条成员记录
     */
    @Transactional
    public WorkspaceView transferOwnership(long actorId, TransferOwnershipRequest request) {
        WorkspaceContext context = WorkspaceContextHolder.require();
        long newOwnerId = request.newOwnerId();
        WorkspaceMemberView actor = lockAndFindActor(context.workspaceId(), actorId);
        if (!"OWNER".equals(actor.role())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "WORKSPACE_OWNERSHIP_TRANSFER_FORBIDDEN",
                    "只有当前 OWNER 可以转让空间所有权");
        }
        if (actorId == newOwnerId) {
            throw new BusinessException(HttpStatus.CONFLICT, "WORKSPACE_OWNERSHIP_TRANSFER_TO_SELF",
                    "新所有者不能是当前 OWNER 本人");
        }
        findTarget(context.workspaceId(), newOwnerId);
        Instant now = Instant.now();
        workspaces.updateMemberRole(context.workspaceId(), actorId, "ADMIN", now)
                .orElseThrow(WorkspaceMemberService::memberNotFound);
        workspaces.updateMemberRole(context.workspaceId(), newOwnerId, "OWNER", now)
                .orElseThrow(WorkspaceMemberService::memberNotFound);
        return workspaces.findActiveMembership(context.workspaceId(), actorId)
                .orElseThrow(WorkspaceMemberService::workspaceNotFound);
    }

    private WorkspaceMemberView lockAndFindActor(long workspaceId, long actorId) {
        if (!workspaces.lockActiveById(workspaceId)) {
            throw workspaceNotFound();
        }
        return workspaces.findActiveMemberForUpdate(workspaceId, actorId)
                .orElseThrow(WorkspaceMemberService::workspaceNotFound);
    }

    private WorkspaceMemberView findTarget(long workspaceId, long targetUserId) {
        return workspaces.findActiveMemberForUpdate(workspaceId, targetUserId)
                .orElseThrow(WorkspaceMemberService::memberNotFound);
    }

    private static void requireManager(String role) {
        if (!"OWNER".equals(role) && !"ADMIN".equals(role)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "WORKSPACE_MEMBER_MANAGEMENT_FORBIDDEN",
                    "只有空间 OWNER 或 ADMIN 可以管理成员");
        }
    }

    private static long parseMemberId(String value) {
        try {
            long id = Long.parseLong(value.trim());
            if (id < 1) throw new NumberFormatException("userId must be positive");
            return id;
        } catch (NumberFormatException | NullPointerException ex) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_WORKSPACE_MEMBER_ID",
                    "空间成员用户 ID 必须是大于等于 1 的整数");
        }
    }

    private static BusinessException memberNotFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "WORKSPACE_MEMBER_NOT_FOUND",
                "目标用户不是当前空间的有效成员");
    }

    private static BusinessException workspaceNotFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "WORKSPACE_NOT_FOUND", "空间不存在或不可访问");
    }
}
