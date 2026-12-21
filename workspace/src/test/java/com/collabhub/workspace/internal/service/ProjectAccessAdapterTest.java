package com.collabhub.workspace.internal.service;

import com.collabhub.platform.project.ProjectAccess;
import com.collabhub.workspace.api.ProjectView;
import com.collabhub.workspace.api.WorkspaceView;
import com.collabhub.workspace.internal.repository.ProjectMemberRepository;
import com.collabhub.workspace.internal.repository.ProjectRepository;
import com.collabhub.workspace.internal.repository.WorkspaceMembershipReader;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * M2-12 有效项目角色解析测试。
 *
 * @date 2026-12-21 15:32
 */
class ProjectAccessAdapterTest {

    private final FakeWorkspaceMembershipReader workspaces = new FakeWorkspaceMembershipReader();
    private final FakeProjectRepository projects = new FakeProjectRepository();
    private final FakeProjectMemberRepository members = new FakeProjectMemberRepository();
    private final ProjectAccessAdapter adapter = new ProjectAccessAdapter(workspaces, projects, members);

    @Test
    void memberWithoutExplicitProjectRoleKeepsDefaultMemberAccess() {
        selectWorkspace("MEMBER");
        projects.active = Optional.of(project());

        ProjectAccess access = adapter.findAccess(7L, 3L, 8L).orElseThrow();

        assertThat(access.role()).isEqualTo("MEMBER");
    }

    @Test
    void guestWithExplicitWriterRoleCanAccessGrantedProject() {
        selectWorkspace("GUEST");
        projects.active = Optional.of(project());
        members.role = Optional.of("WRITER");

        ProjectAccess access = adapter.findAccess(7L, 3L, 8L).orElseThrow();

        assertThat(access.role()).isEqualTo("WRITER");
    }

    @Test
    void guestWithoutGrantCannotAccessProject() {
        selectWorkspace("GUEST");
        projects.active = Optional.of(project());

        assertThat(adapter.findAccess(7L, 3L, 8L)).isEmpty();
    }

    @Test
    void ownerCanResolveDeletedProjectOnlyForRestoreAuthorization() {
        selectWorkspace("OWNER");
        projects.includingDeleted = Optional.of(project());

        assertThat(adapter.findAccess(7L, 3L, 8L)).isEmpty();
        assertThat(adapter.findAccessIncludingDeleted(7L, 3L, 8L)).isPresent();
    }

    private void selectWorkspace(String role) {
        workspaces.result = Optional.of(new WorkspaceView(7L, "空间", "workspace-7", "ACTIVE", role, Instant.now()));
    }

    private static ProjectView project() {
        Instant now = Instant.now();
        return new ProjectView(3L, 7L, "项目", "", "📁", "#4F46E5", 8L, now, now);
    }

    private static final class FakeWorkspaceMembershipReader implements WorkspaceMembershipReader {
        private Optional<WorkspaceView> result = Optional.empty();

        @Override
        public Optional<WorkspaceView> findActiveMembership(long workspaceId, long userId) {
            return result;
        }
    }

    private static final class FakeProjectRepository extends ProjectRepository {
        private Optional<ProjectView> active = Optional.empty();
        private Optional<ProjectView> includingDeleted = Optional.empty();

        private FakeProjectRepository() {
            super((com.collabhub.workspace.internal.mapper.ProjectMapper) java.lang.reflect.Proxy.newProxyInstance(
                    com.collabhub.workspace.internal.mapper.ProjectMapper.class.getClassLoader(),
                    new Class<?>[]{com.collabhub.workspace.internal.mapper.ProjectMapper.class},
                    (proxy, method, args) -> { throw new UnsupportedOperationException(); }));
        }

        @Override
        public Optional<ProjectView> findActiveById(long workspaceId, long projectId) {
            return active;
        }

        @Override
        public Optional<ProjectView> findByIdIncludingDeleted(long workspaceId, long projectId) {
            return includingDeleted;
        }
    }

    private static final class FakeProjectMemberRepository extends ProjectMemberRepository {
        private Optional<String> role = Optional.empty();

        private FakeProjectMemberRepository() {
            super((com.collabhub.workspace.internal.mapper.ProjectMemberMapper) java.lang.reflect.Proxy.newProxyInstance(
                    com.collabhub.workspace.internal.mapper.ProjectMemberMapper.class.getClassLoader(),
                    new Class<?>[]{com.collabhub.workspace.internal.mapper.ProjectMemberMapper.class},
                    (proxy, method, args) -> { throw new UnsupportedOperationException(); }));
        }

        @Override
        public Optional<String> findActiveRole(long workspaceId, long projectId, long userId) {
            return role;
        }
    }
}
