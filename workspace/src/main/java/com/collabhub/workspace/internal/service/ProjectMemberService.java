package com.collabhub.workspace.internal.service;

import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.project.ProjectAccess;
import com.collabhub.platform.project.ProjectAccessPort;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.ProjectMemberView;
import com.collabhub.workspace.api.UpdateProjectMemberRequest;
import com.collabhub.workspace.internal.repository.ProjectMemberRepository;
import com.collabhub.workspace.internal.repository.WorkspaceMembershipReader;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

import static java.util.Objects.requireNonNull;

/**
 * M2-12 项目成员列表、角色分配与移除。
 *
 * @date 2026-12-21 15:32
 */
@Service
public class ProjectMemberService {

    private final ProjectAccessPort projectAccess;
    private final WorkspaceMembershipReader workspaces;
    private final ProjectMemberRepository members;

    public ProjectMemberService(ProjectAccessPort projectAccess,
                                WorkspaceMembershipReader workspaces,
                                ProjectMemberRepository members) {
        this.projectAccess = requireNonNull(projectAccess);
        this.workspaces = requireNonNull(workspaces);
        this.members = requireNonNull(members);
    }

    @Transactional(readOnly = true)
    public List<ProjectMemberView> list(long userId, String rawProjectId) {
        WorkspaceContext context = WorkspaceContextHolder.require();
        long projectId = parseProjectId(rawProjectId);
        access(context, projectId, userId);
        return members.findActiveByProject(context.workspaceId(), projectId);
    }

    @Transactional
    public ProjectMemberView put(long userId, String rawProjectId, long targetUserId,
                                 UpdateProjectMemberRequest request) {
        WorkspaceContext context = WorkspaceContextHolder.require();
        long projectId = parseProjectId(rawProjectId);
        requireManager(access(context, projectId, userId));
        workspaces.findActiveMembership(context.workspaceId(), targetUserId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND,
                        "WORKSPACE_MEMBER_NOT_FOUND", "目标用户不是当前空间的有效成员"));
        return members.upsert(context.workspaceId(), projectId, targetUserId, request.role(), Instant.now());
    }

    @Transactional
    public void remove(long userId, String rawProjectId, long targetUserId) {
        WorkspaceContext context = WorkspaceContextHolder.require();
        long projectId = parseProjectId(rawProjectId);
        requireManager(access(context, projectId, userId));
        int updated = members.softDelete(context.workspaceId(), projectId, targetUserId, Instant.now());
        if (updated != 1) {
            throw new BusinessException(HttpStatus.NOT_FOUND,
                    "PROJECT_MEMBER_NOT_FOUND", "项目成员不存在或已被移除");
        }
    }

    private ProjectAccess access(WorkspaceContext context, long projectId, long userId) {
        return projectAccess.findAccess(context.workspaceId(), projectId, userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND,
                        "PROJECT_NOT_FOUND", "项目不存在或不可访问"));
    }

    private static void requireManager(ProjectAccess access) {
        switch (access.role()) {
            case "OWNER", "ADMIN", "MANAGER" -> {
            }
            default -> throw new BusinessException(HttpStatus.FORBIDDEN,
                    "PROJECT_MANAGEMENT_FORBIDDEN", "当前角色没有管理项目的权限");
        }
    }

    private static long parseProjectId(String value) {
        try {
            long id = Long.parseLong(value.trim());
            if (id < 1) throw new NumberFormatException();
            return id;
        } catch (NumberFormatException | NullPointerException ex) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "INVALID_PROJECT_ID", "项目 ID 必须是大于等于 1 的整数");
        }
    }
}
