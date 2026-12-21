package com.collabhub.workspace.internal.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.collabhub.workspace.api.ProjectMemberView;
import com.collabhub.workspace.internal.entity.ProjectMemberEntity;
import com.collabhub.workspace.internal.mapper.ProjectMemberMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * 项目成员持久化适配层，所有读取都限定空间、项目和软删除状态。
 *
 * @date 2026-12-21 15:32
 */
@Repository
public class ProjectMemberRepository {

    private final ProjectMemberMapper memberMapper;

    public ProjectMemberRepository(ProjectMemberMapper memberMapper) {
        this.memberMapper = requireNonNull(memberMapper);
    }

    public Optional<String> findActiveRole(long workspaceId, long projectId, long userId) {
        ProjectMemberEntity entity = memberMapper.selectOne(new LambdaQueryWrapper<ProjectMemberEntity>()
                .eq(ProjectMemberEntity::getWorkspaceId, workspaceId)
                .eq(ProjectMemberEntity::getProjectId, projectId)
                .eq(ProjectMemberEntity::getUserId, userId)
                .isNull(ProjectMemberEntity::getDeletedAt));
        return Optional.ofNullable(entity).map(ProjectMemberEntity::getRole);
    }

    public List<ProjectMemberView> findActiveByProject(long workspaceId, long projectId) {
        return memberMapper.selectList(new LambdaQueryWrapper<ProjectMemberEntity>()
                        .eq(ProjectMemberEntity::getWorkspaceId, workspaceId)
                        .eq(ProjectMemberEntity::getProjectId, projectId)
                        .isNull(ProjectMemberEntity::getDeletedAt)
                        .orderByAsc(ProjectMemberEntity::getCreatedAt)
                        .orderByAsc(ProjectMemberEntity::getId))
                .stream().map(this::toView).toList();
    }

    public ProjectMemberView upsert(long workspaceId, long projectId, long userId, String role, Instant now) {
        memberMapper.upsert(workspaceId, projectId, userId, role, utc(now));
        ProjectMemberEntity entity = memberMapper.selectOne(new LambdaQueryWrapper<ProjectMemberEntity>()
                .eq(ProjectMemberEntity::getWorkspaceId, workspaceId)
                .eq(ProjectMemberEntity::getProjectId, projectId)
                .eq(ProjectMemberEntity::getUserId, userId)
                .isNull(ProjectMemberEntity::getDeletedAt));
        if (entity == null) {
            throw new IllegalStateException("项目成员 upsert 后无法读取记录");
        }
        return toView(entity);
    }

    public int softDelete(long workspaceId, long projectId, long userId, Instant now) {
        return memberMapper.update(null, new LambdaUpdateWrapper<ProjectMemberEntity>()
                .eq(ProjectMemberEntity::getWorkspaceId, workspaceId)
                .eq(ProjectMemberEntity::getProjectId, projectId)
                .eq(ProjectMemberEntity::getUserId, userId)
                .isNull(ProjectMemberEntity::getDeletedAt)
                .set(ProjectMemberEntity::getDeletedAt, utc(now))
                .set(ProjectMemberEntity::getUpdatedAt, utc(now)));
    }

    private ProjectMemberView toView(ProjectMemberEntity entity) {
        return new ProjectMemberView(entity.getProjectId(), entity.getUserId(), entity.getRole(),
                instant(entity.getCreatedAt()), instant(entity.getUpdatedAt()));
    }

    private static LocalDateTime utc(Instant value) {
        return LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime value) {
        return value.toInstant(ZoneOffset.UTC);
    }
}
