package com.collabhub.workspace.internal.service;

import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.project.ProjectAccess;
import com.collabhub.platform.project.ProjectAccessPort;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.ProjectMemberView;
import com.collabhub.workspace.api.UpdateProjectMemberRequest;
import com.collabhub.workspace.api.WorkspaceView;
import com.collabhub.workspace.internal.repository.ProjectMemberRepository;
import com.collabhub.workspace.internal.repository.WorkspaceMembershipReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * M2-12 项目成员管理规则测试。
 *
 * @date 2026-12-21 15:32
 */
class ProjectMemberServiceTest {

    private final FakeAccessPort access = new FakeAccessPort();
    private final FakeWorkspaceMembershipReader workspaces = new FakeWorkspaceMembershipReader();
    private final FakeProjectMemberRepository members = new FakeProjectMemberRepository();
    private final ProjectMemberService service = new ProjectMemberService(access, workspaces, members);

    @AfterEach
    void clearContext() {
        WorkspaceContextHolder.clear();
    }

    @Test
    void managerCanAssignRoleToWorkspaceMember() {
        selectWorkspace("MANAGER");
        workspaces.result = Optional.of(workspace("MEMBER"));

        ProjectMemberView result = service.put(8L, "3", 9L, new UpdateProjectMemberRequest("WRITER"));

        assertThat(members.upsertRole).isEqualTo("WRITER");
        assertThat(members.upsertUserId).isEqualTo(9L);
        assertThat(result.role()).isEqualTo("WRITER");
    }

    @Test
    void writerCannotManageMembers() {
        selectWorkspace("WRITER");

        assertThatThrownBy(() -> service.put(8L, "3", 9L, new UpdateProjectMemberRequest("READER")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("PROJECT_MANAGEMENT_FORBIDDEN");
        assertThat(members.upsertCount).isZero();
    }

    @Test
    void rejectsTargetUserOutsideWorkspace() {
        selectWorkspace("OWNER");
        workspaces.result = Optional.empty();

        assertThatThrownBy(() -> service.put(8L, "3", 99L, new UpdateProjectMemberRequest("READER")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WORKSPACE_MEMBER_NOT_FOUND");
        assertThat(members.upsertCount).isZero();
    }

    private static void selectWorkspace(String role) {
        WorkspaceContextHolder.set(new WorkspaceContext(7L, role));
    }

    private static WorkspaceView workspace(String role) {
        return new WorkspaceView(7L, "空间", "workspace-7", "ACTIVE", role, Instant.now());
    }

    private static final class FakeAccessPort implements ProjectAccessPort {
        @Override
        public Optional<ProjectAccess> findAccess(long workspaceId, long projectId, long userId) {
            String role = WorkspaceContextHolder.require().role();
            return Optional.of(new ProjectAccess(workspaceId, projectId, role));
        }

        @Override
        public Optional<ProjectAccess> findAccessIncludingDeleted(long workspaceId, long projectId, long userId) {
            return findAccess(workspaceId, projectId, userId);
        }
    }

    private static final class FakeWorkspaceMembershipReader implements WorkspaceMembershipReader {
        private Optional<WorkspaceView> result = Optional.empty();

        @Override
        public Optional<WorkspaceView> findActiveMembership(long workspaceId, long userId) {
            return result;
        }
    }

    private static final class FakeProjectMemberRepository extends ProjectMemberRepository {
        private int upsertCount;
        private long upsertUserId;
        private String upsertRole;

        private FakeProjectMemberRepository() {
            super((com.collabhub.workspace.internal.mapper.ProjectMemberMapper) java.lang.reflect.Proxy.newProxyInstance(
                    com.collabhub.workspace.internal.mapper.ProjectMemberMapper.class.getClassLoader(),
                    new Class<?>[]{com.collabhub.workspace.internal.mapper.ProjectMemberMapper.class},
                    (proxy, method, args) -> { throw new UnsupportedOperationException(); }));
        }

        @Override
        public ProjectMemberView upsert(long workspaceId, long projectId, long userId, String role, Instant now) {
            upsertCount++;
            upsertUserId = userId;
            upsertRole = role;
            return new ProjectMemberView(projectId, userId, role, now, now);
        }
    }
}
