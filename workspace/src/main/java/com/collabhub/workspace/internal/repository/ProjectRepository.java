package com.collabhub.workspace.internal.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.collabhub.platform.api.PageQuery;
import com.collabhub.platform.api.PageResponse;
import com.collabhub.workspace.api.ProjectView;
import com.collabhub.workspace.internal.entity.ProjectEntity;
import com.collabhub.workspace.internal.mapper.ProjectMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * 项目持久化适配层。
 *
 * <p>把 MyBatis 实体、主键回填和 UTC 转换限制在持久层内。Service 传入的 workspaceId
 * 必须已经过成员校验，本类不接受客户端原始请求，也不负责角色判断。
 *
 * @date 2026-12-21 14:23
 */
@Repository
public class ProjectRepository {

    private final ProjectMapper projectMapper;

    public ProjectRepository(ProjectMapper projectMapper) {
        this.projectMapper = requireNonNull(projectMapper);
    }

    /**
     * 在当前空间写入一个未删除项目。
     *
     * @return 包含数据库自增 ID 的公开项目视图
     * @throws IllegalStateException 驱动未回填项目 ID 时抛出
     */
    public ProjectView insert(long workspaceId, long createdBy, String name, String description,
                              String icon, String color, Instant now) {
        ProjectEntity entity = new ProjectEntity();
        entity.setWorkspaceId(workspaceId);
        entity.setCreatedBy(createdBy);
        entity.setName(name);
        entity.setDescription(description);
        entity.setIcon(icon);
        entity.setColor(color);
        entity.setCreatedAt(utc(now));
        entity.setUpdatedAt(utc(now));
        projectMapper.insert(entity);

        if (entity.getId() == null) {
            throw new IllegalStateException("插入 project 后没有拿到自增主键");
        }
        return new ProjectView(entity.getId(), workspaceId, name, description, icon, color,
                createdBy, now, now);
    }

    /**
     * 分页读取当前空间的未删除项目。
     *
     * <p>租户和软删除条件先限定数据范围，再以创建时间和唯一 ID 倒序保证翻页稳定。
     * Page 是 MyBatis 类型，只在本方法内部使用，返回前转换为平台统一分页 DTO。
     */
    public PageResponse<ProjectView> findActivePage(long workspaceId, PageQuery query) {
        Page<ProjectEntity> result = projectMapper.selectPage(
                new Page<>(query.page(), query.size()),
                new LambdaQueryWrapper<ProjectEntity>()
                        .eq(ProjectEntity::getWorkspaceId, workspaceId)
                        .isNull(ProjectEntity::getDeletedAt)
                        .orderByDesc(ProjectEntity::getCreatedAt)
                        .orderByDesc(ProjectEntity::getId));

        return new PageResponse<>(query.page(), query.size(), result.getTotal(),
                result.getRecords().stream().map(this::toView).toList());
    }

    /**
     * 按项目 ID 和当前空间读取未删除项目。
     *
     * <p>三个条件必须在同一条 SQL 中完成，跨空间与不存在都表现为 empty，
     * 防止先按 ID 读出其他空间数据后再做判断。
     */
    public Optional<ProjectView> findActiveById(long workspaceId, long projectId) {
        ProjectEntity entity = projectMapper.selectOne(new LambdaQueryWrapper<ProjectEntity>()
                .eq(ProjectEntity::getId, projectId)
                .eq(ProjectEntity::getWorkspaceId, workspaceId)
                .isNull(ProjectEntity::getDeletedAt));
        return Optional.ofNullable(entity).map(this::toView);
    }

    /** 仅供恢复授权和恢复操作使用。 */
    public Optional<ProjectView> findByIdIncludingDeleted(long workspaceId, long projectId) {
        ProjectEntity entity = projectMapper.selectOne(new LambdaQueryWrapper<ProjectEntity>()
                .eq(ProjectEntity::getId, projectId)
                .eq(ProjectEntity::getWorkspaceId, workspaceId));
        return Optional.ofNullable(entity).map(this::toView);
    }

    public Optional<ProjectView> updateActive(long workspaceId, long projectId, String name, String description,
                                              String icon, String color, Instant now) {
        int updated = projectMapper.update(null, new LambdaUpdateWrapper<ProjectEntity>()
                .eq(ProjectEntity::getId, projectId)
                .eq(ProjectEntity::getWorkspaceId, workspaceId)
                .isNull(ProjectEntity::getDeletedAt)
                .set(name != null, ProjectEntity::getName, name)
                .set(description != null, ProjectEntity::getDescription, description)
                .set(icon != null, ProjectEntity::getIcon, icon)
                .set(color != null, ProjectEntity::getColor, color)
                .set(ProjectEntity::getUpdatedAt, utc(now)));
        return updated == 1 ? findActiveById(workspaceId, projectId) : Optional.empty();
    }

    public int softDeleteActive(long workspaceId, long projectId, Instant now) {
        return projectMapper.update(null, new LambdaUpdateWrapper<ProjectEntity>()
                .eq(ProjectEntity::getId, projectId)
                .eq(ProjectEntity::getWorkspaceId, workspaceId)
                .isNull(ProjectEntity::getDeletedAt)
                .set(ProjectEntity::getDeletedAt, utc(now))
                .set(ProjectEntity::getUpdatedAt, utc(now)));
    }

    public Optional<ProjectView> restoreDeleted(long workspaceId, long projectId, Instant now) {
        int updated = projectMapper.update(null, new LambdaUpdateWrapper<ProjectEntity>()
                .eq(ProjectEntity::getId, projectId)
                .eq(ProjectEntity::getWorkspaceId, workspaceId)
                .isNotNull(ProjectEntity::getDeletedAt)
                .set(ProjectEntity::getDeletedAt, null)
                .set(ProjectEntity::getUpdatedAt, utc(now)));
        return updated == 1 ? findActiveById(workspaceId, projectId) : Optional.empty();
    }

    /** GUEST 只读取显式授权项目，member 软删除同样参与过滤。 */
    public PageResponse<ProjectView> findAuthorizedPage(long workspaceId, long userId, PageQuery query) {
        long offset = (long) (query.page() - 1) * query.size();
        long total = projectMapper.countAuthorizedByWorkspace(workspaceId, userId);
        return new PageResponse<>(query.page(), query.size(), total,
                projectMapper.selectAuthorizedPage(workspaceId, userId, offset, query.size())
                        .stream().map(this::toView).toList());
    }

    private ProjectView toView(ProjectEntity entity) {
        return new ProjectView(entity.getId(), entity.getWorkspaceId(), entity.getName(),
                entity.getDescription(), entity.getIcon(), entity.getColor(), entity.getCreatedBy(),
                instant(entity.getCreatedAt()), instant(entity.getUpdatedAt()));
    }

    private static Instant instant(LocalDateTime value) {
        return value.toInstant(ZoneOffset.UTC);
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
