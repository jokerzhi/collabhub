package com.collabhub.workspace.internal.service;

import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.CreateProjectRequest;
import com.collabhub.workspace.api.ProjectView;
import com.collabhub.workspace.internal.repository.ProjectRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * FR-PRJ-001 创建项目的业务规则测试。
 *
 * <p>验证空间角色、服务端租户与创建者来源、字段规范化及默认值。
 * 使用内存 Repository 假实现，不启动 Spring 或连接数据库。
 *
 * @date 2026-12-21 14:23
 */
class ProjectServiceTest {

    private final FakeProjectRepository projects = new FakeProjectRepository();
    private final ProjectService service = new ProjectService(projects);

    @AfterEach
    void clearWorkspaceContext() {
        WorkspaceContextHolder.clear();
    }

    @ParameterizedTest
    @ValueSource(strings = {"OWNER", "ADMIN", "MEMBER"})
    void createsProjectForWritableWorkspaceRoles(String role) {
        selectWorkspace(role);

        ProjectView view = service.create(8L, new CreateProjectRequest(
                "  产品文档  ", "  需求与设计  ", "  📚  ", "#a1b2c3"));

        assertThat(projects.workspaceId).isEqualTo(7L);
        assertThat(projects.createdBy).isEqualTo(8L);
        assertThat(projects.name).isEqualTo("产品文档");
        assertThat(projects.description).isEqualTo("需求与设计");
        assertThat(projects.icon).isEqualTo("📚");
        assertThat(projects.color).isEqualTo("#A1B2C3");
        assertThat(view.id()).isEqualTo(1L);
        assertThat(view.workspaceId()).isEqualTo(7L);
        assertThat(view.createdBy()).isEqualTo(8L);
    }

    @Test
    void appliesDefaultsToOptionalFields() {
        selectWorkspace("OWNER");

        ProjectView view = service.create(8L, new CreateProjectRequest("默认项目", null, null, null));

        assertThat(view.description()).isEmpty();
        assertThat(view.icon()).isEqualTo("📁");
        assertThat(view.color()).isEqualTo("#4F46E5");
    }

    @Test
    void rejectsGuestWithoutWritingProject() {
        selectWorkspace("GUEST");

        assertThatThrownBy(() -> service.create(8L,
                new CreateProjectRequest("访客项目", null, null, null)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("PROJECT_CREATION_FORBIDDEN");

        assertThat(projects.insertCount).isZero();
    }

    @Test
    void requiresValidatedWorkspaceContext() {
        assertThatThrownBy(() -> service.create(8L,
                new CreateProjectRequest("无空间项目", null, null, null)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo("WORKSPACE_CONTEXT_REQUIRED");

        assertThat(projects.insertCount).isZero();
    }

    private static void selectWorkspace(String role) {
        WorkspaceContextHolder.set(new WorkspaceContext(7L, role));
    }

    private static final class FakeProjectRepository extends ProjectRepository {
        private long workspaceId;
        private long createdBy;
        private String name;
        private String description;
        private String icon;
        private String color;
        private int insertCount;

        private FakeProjectRepository() {
            super((com.collabhub.workspace.internal.mapper.ProjectMapper) java.lang.reflect.Proxy.newProxyInstance(
                    com.collabhub.workspace.internal.mapper.ProjectMapper.class.getClassLoader(),
                    new Class<?>[]{com.collabhub.workspace.internal.mapper.ProjectMapper.class},
                    (proxy, method, args) -> {
                        throw new UnsupportedOperationException("单元测试不应访问数据库");
                    }));
        }

        @Override
        public ProjectView insert(long workspaceId, long createdBy, String name, String description,
                                  String icon, String color, Instant now) {
            insertCount++;
            this.workspaceId = workspaceId;
            this.createdBy = createdBy;
            this.name = name;
            this.description = description;
            this.icon = icon;
            this.color = color;
            return new ProjectView(1L, workspaceId, name, description, icon, color, createdBy, now, now);
        }
    }
}
