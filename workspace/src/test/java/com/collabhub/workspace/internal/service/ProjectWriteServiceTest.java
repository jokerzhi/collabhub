package com.collabhub.workspace.internal.service;

import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.project.ProjectAccess;
import com.collabhub.platform.project.ProjectAccessPort;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.ProjectView;
import com.collabhub.workspace.api.UpdateProjectRequest;
import com.collabhub.workspace.internal.repository.ProjectRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * M2-12 项目修改、删除与恢复测试。
 *
 * @date 2026-12-21 15:32
 */
class ProjectWriteServiceTest {

    private final FakeProjectRepository projects = new FakeProjectRepository();
    private final FakeAccessPort access = new FakeAccessPort();
    private final ProjectService service = new ProjectService(projects, access);

    @AfterEach
    void clearContext() {
        WorkspaceContextHolder.clear();
    }

    @Test
    void managerUpdatesOnlyProvidedFields() {
        selectWorkspace("MANAGER");

        ProjectView result = service.update(8L, "3", new UpdateProjectRequest("  新名称  ", null, null, "#a1b2c3"));

        assertThat(projects.updatedName).isEqualTo("新名称");
        assertThat(projects.updatedDescription).isNull();
        assertThat(projects.updatedColor).isEqualTo("#A1B2C3");
        assertThat(result.name()).isEqualTo("新名称");
    }

    @Test
    void writerCannotManageProject() {
        selectWorkspace("WRITER");

        assertThatThrownBy(() -> service.update(8L, "3", new UpdateProjectRequest("新名称", null, null, null)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("PROJECT_MANAGEMENT_FORBIDDEN");
        assertThat(projects.updateCount).isZero();
    }

    @Test
    void managerDeletesAndRestoresProject() {
        selectWorkspace("MANAGER");

        service.delete(8L, "3");
        service.restore(8L, "3");

        assertThat(projects.deletedProjectId).isEqualTo(3L);
        assertThat(projects.restoredProjectId).isEqualTo(3L);
    }

    private static void selectWorkspace(String role) {
        WorkspaceContextHolder.set(new WorkspaceContext(7L, role));
    }

    private static ProjectView project(String name) {
        Instant now = Instant.now();
        return new ProjectView(3L, 7L, name, "", "📁", "#4F46E5", 8L, now, now);
    }

    private static final class FakeAccessPort implements ProjectAccessPort {
        @Override
        public Optional<ProjectAccess> findAccess(long workspaceId, long projectId, long userId) {
            return Optional.of(new ProjectAccess(workspaceId, projectId, WorkspaceContextHolder.require().role()));
        }

        @Override
        public Optional<ProjectAccess> findAccessIncludingDeleted(long workspaceId, long projectId, long userId) {
            return findAccess(workspaceId, projectId, userId);
        }
    }

    private static final class FakeProjectRepository extends ProjectRepository {
        private int updateCount;
        private String updatedName;
        private String updatedDescription;
        private String updatedColor;
        private long deletedProjectId;
        private long restoredProjectId;

        private FakeProjectRepository() {
            super((com.collabhub.workspace.internal.mapper.ProjectMapper) java.lang.reflect.Proxy.newProxyInstance(
                    com.collabhub.workspace.internal.mapper.ProjectMapper.class.getClassLoader(),
                    new Class<?>[]{com.collabhub.workspace.internal.mapper.ProjectMapper.class},
                    (proxy, method, args) -> { throw new UnsupportedOperationException(); }));
        }

        @Override
        public Optional<ProjectView> updateActive(long workspaceId, long projectId, String name, String description,
                                                  String icon, String color, Instant now) {
            updateCount++;
            updatedName = name;
            updatedDescription = description;
            updatedColor = color;
            return Optional.of(project(name));
        }

        @Override
        public int softDeleteActive(long workspaceId, long projectId, Instant now) {
            deletedProjectId = projectId;
            return 1;
        }

        @Override
        public Optional<ProjectView> restoreDeleted(long workspaceId, long projectId, Instant now) {
            restoredProjectId = projectId;
            return Optional.of(project("项目"));
        }
    }
}
