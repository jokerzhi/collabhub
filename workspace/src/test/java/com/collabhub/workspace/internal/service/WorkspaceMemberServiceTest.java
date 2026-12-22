package com.collabhub.workspace.internal.service;

import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.TransferOwnershipRequest;
import com.collabhub.workspace.api.UpdateWorkspaceMemberRequest;
import com.collabhub.workspace.api.WorkspaceMemberView;
import com.collabhub.workspace.api.WorkspaceView;
import com.collabhub.workspace.internal.mapper.WorkspaceMapper;
import com.collabhub.workspace.internal.mapper.WorkspaceMemberMapper;
import com.collabhub.workspace.internal.repository.WorkspaceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * M2-14 空间成员角色、移除和所有权转让的并发前提与业务边界。
 *
 * @date 2026-12-22 11:15
 */
class WorkspaceMemberServiceTest {

    private final FakeWorkspaceRepository workspaces = new FakeWorkspaceRepository();
    private final WorkspaceMemberService service = new WorkspaceMemberService(workspaces);

    @BeforeEach
    void setUp() {
        workspaces.active.put(1L, member(1L, "OWNER"));
        workspaces.active.put(2L, member(2L, "MEMBER"));
    }

    @AfterEach
    void clearContext() {
        WorkspaceContextHolder.clear();
    }

    @Test
    void adminChangesMemberRoleUnderWorkspaceLock() {
        workspaces.active.put(3L, member(3L, "ADMIN"));
        selectWorkspace("ADMIN");

        WorkspaceMemberView changed = service.changeRole(3L, "2", new UpdateWorkspaceMemberRequest("GUEST"));

        assertThat(changed.role()).isEqualTo("GUEST");
        assertThat(workspaces.active.get(2L).role()).isEqualTo("GUEST");
        assertThat(workspaces.lockCount).isEqualTo(1);
    }

    @Test
    void regularMemberCannotManageMembers() {
        selectWorkspace("MEMBER");

        assertThatThrownBy(() -> service.changeRole(2L, "1", new UpdateWorkspaceMemberRequest("MEMBER")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WORKSPACE_MEMBER_MANAGEMENT_FORBIDDEN");
        assertThat(workspaces.lockCount).isEqualTo(1);
        assertThat(workspaces.active.get(1L).role()).isEqualTo("OWNER");
    }

    @Test
    void ownerCannotBeRemovedOrDemotedThroughMemberEndpoints() {
        selectWorkspace("OWNER");

        assertThatThrownBy(() -> service.remove(1L, "1"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WORKSPACE_OWNER_REMOVAL_FORBIDDEN");
        assertThatThrownBy(() -> service.changeRole(1L, "1", new UpdateWorkspaceMemberRequest("ADMIN")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("OWNER_ROLE_TRANSFER_REQUIRED");
        assertThat(workspaces.active.get(1L).role()).isEqualTo("OWNER");
    }

    @Test
    void ownerTransfersOwnershipAndBecomesAdmin() {
        selectWorkspace("OWNER");

        WorkspaceView result = service.transferOwnership(1L, new TransferOwnershipRequest(2L));

        assertThat(result.role()).isEqualTo("ADMIN");
        assertThat(workspaces.active.get(1L).role()).isEqualTo("ADMIN");
        assertThat(workspaces.active.get(2L).role()).isEqualTo("OWNER");
        assertThat(workspaces.active.values().stream().filter(item -> item.role().equals("OWNER")).count()).isEqualTo(1);
    }

    @Test
    void nonOwnerCannotTransferAndMissingTargetIsHidden() {
        selectWorkspace("MEMBER");
        assertThatThrownBy(() -> service.transferOwnership(2L, new TransferOwnershipRequest(1L)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WORKSPACE_OWNERSHIP_TRANSFER_FORBIDDEN");

        selectWorkspace("OWNER");
        assertThatThrownBy(() -> service.transferOwnership(1L, new TransferOwnershipRequest(99L)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WORKSPACE_MEMBER_NOT_FOUND");
        assertThat(workspaces.active.get(1L).role()).isEqualTo("OWNER");
    }

    private static void selectWorkspace(String role) {
        WorkspaceContextHolder.set(new WorkspaceContext(7L, role));
    }

    private static WorkspaceMemberView member(long userId, String role) {
        Instant now = Instant.parse("2026-12-22T00:00:00Z");
        return new WorkspaceMemberView(7L, userId, role, now, now);
    }

    private static final class FakeWorkspaceRepository extends WorkspaceRepository {
        private final Map<Long, WorkspaceMemberView> active = new HashMap<>();
        private int lockCount;

        private FakeWorkspaceRepository() {
            super(proxy(WorkspaceMapper.class), proxy(WorkspaceMemberMapper.class));
        }

        @Override
        public boolean lockActiveById(long workspaceId) {
            lockCount++;
            return workspaceId == 7L;
        }

        @Override
        public Optional<WorkspaceMemberView> findActiveMemberForUpdate(long workspaceId, long userId) {
            return Optional.ofNullable(active.get(userId));
        }

        @Override
        public Optional<WorkspaceMemberView> updateMemberRole(long workspaceId, long userId, String role, Instant now) {
            WorkspaceMemberView old = active.get(userId);
            if (old == null) {
                return Optional.empty();
            }
            WorkspaceMemberView changed = new WorkspaceMemberView(workspaceId, userId, role, old.createdAt(), now);
            active.put(userId, changed);
            return Optional.of(changed);
        }

        @Override
        public int softDeleteMember(long workspaceId, long userId, Instant now) {
            return active.remove(userId) == null ? 0 : 1;
        }

        @Override
        public Optional<WorkspaceView> findActiveMembership(long workspaceId, long userId) {
            WorkspaceMemberView member = active.get(userId);
            if (member == null) {
                return Optional.empty();
            }
            return Optional.of(new WorkspaceView(workspaceId, "空间", "workspace-7", "ACTIVE",
                    member.role(), member.createdAt()));
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> { throw new UnsupportedOperationException(); });
    }
}
