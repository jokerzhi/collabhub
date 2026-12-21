package com.collabhub.workspace.internal.service;

import com.collabhub.platform.project.ProjectAccess;
import com.collabhub.platform.project.ProjectAccessPort;
import com.collabhub.workspace.api.ProjectView;
import com.collabhub.workspace.api.WorkspaceView;
import com.collabhub.workspace.internal.repository.ProjectMemberRepository;
import com.collabhub.workspace.internal.repository.ProjectRepository;
import com.collabhub.workspace.internal.repository.WorkspaceMembershipReader;
import org.springframework.stereotype.Component;

import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * 将空间角色与项目覆盖角色合成为有效项目权限。
 *
 * @date 2026-12-21 15:32
 */
@Component
public class ProjectAccessAdapter implements ProjectAccessPort {

    private final WorkspaceMembershipReader workspaces;
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;

    public ProjectAccessAdapter(WorkspaceMembershipReader workspaces,
                                ProjectRepository projects,
                                ProjectMemberRepository members) {
        this.workspaces = requireNonNull(workspaces);
        this.projects = requireNonNull(projects);
        this.members = requireNonNull(members);
    }

    @Override
    public Optional<ProjectAccess> findAccess(long workspaceId, long projectId, long userId) {
        return resolve(workspaceId, projectId, userId, false);
    }

    @Override
    public Optional<ProjectAccess> findAccessIncludingDeleted(long workspaceId, long projectId, long userId) {
        return resolve(workspaceId, projectId, userId, true);
    }

    private Optional<ProjectAccess> resolve(long workspaceId, long projectId, long userId, boolean includeDeleted) {
        Optional<WorkspaceView> membership = workspaces.findActiveMembership(workspaceId, userId);
        if (membership.isEmpty()) {
            return Optional.empty();
        }
        Optional<ProjectView> project = includeDeleted
                ? projects.findByIdIncludingDeleted(workspaceId, projectId)
                : projects.findActiveById(workspaceId, projectId);
        if (project.isEmpty()) {
            return Optional.empty();
        }

        Optional<String> projectRole = members.findActiveRole(workspaceId, projectId, userId);
        return switch (membership.get().role()) {
            case "OWNER", "ADMIN" -> Optional.of(new ProjectAccess(workspaceId, projectId, membership.get().role()));
            case "MEMBER" -> Optional.of(new ProjectAccess(workspaceId, projectId, projectRole.orElse("MEMBER")));
            case "GUEST" -> projectRole.map(role -> new ProjectAccess(workspaceId, projectId, role));
            default -> Optional.empty();
        };
    }
}
