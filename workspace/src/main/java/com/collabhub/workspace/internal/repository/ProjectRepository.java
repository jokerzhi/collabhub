package com.collabhub.workspace.internal.repository;

import com.collabhub.workspace.api.ProjectView;
import com.collabhub.workspace.internal.entity.ProjectEntity;
import com.collabhub.workspace.internal.mapper.ProjectMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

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

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
