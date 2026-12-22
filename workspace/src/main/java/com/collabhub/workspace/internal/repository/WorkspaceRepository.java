package com.collabhub.workspace.internal.repository;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.collabhub.workspace.api.WorkspaceMemberView;
import com.collabhub.workspace.api.WorkspaceView;
import com.collabhub.workspace.internal.entity.WorkspaceEntity;
import com.collabhub.workspace.internal.entity.WorkspaceMemberEntity;
import com.collabhub.workspace.internal.mapper.WorkspaceMapper;
import com.collabhub.workspace.internal.mapper.WorkspaceMemberMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * 工作空间与成员关系的持久化适配层。
 * 创建空间仍由原事务写入 OWNER；邀请、角色和所有权写入统一通过空间根锁串行化。
 * MyBatis 实体、主键回填和 UTC 转换不泄漏到 Service。
 *
 * @date 2026-12-18 15:23
 */
@Repository
public class WorkspaceRepository implements WorkspaceMembershipReader {

    private final WorkspaceMapper workspaceMapper;
    private final WorkspaceMemberMapper memberMapper;

    public WorkspaceRepository(WorkspaceMapper workspaceMapper, WorkspaceMemberMapper memberMapper) {
        this.workspaceMapper = requireNonNull(workspaceMapper);
        this.memberMapper = requireNonNull(memberMapper);
    }

    public WorkspaceView insertWithOwner(String name, String slug, long ownerId, Instant now) {
        WorkspaceEntity workspace = new WorkspaceEntity();
        workspace.setName(name);
        workspace.setSlug(slug);
        workspace.setStatus("ACTIVE");
        workspace.setCreatedAt(utc(now));
        workspace.setUpdatedAt(utc(now));
        workspaceMapper.insert(workspace);
        if (workspace.getId() == null) {
            throw new IllegalStateException("插入 workspace 后没有拿到自增主键");
        }

        WorkspaceMemberEntity owner = new WorkspaceMemberEntity();
        owner.setWorkspaceId(workspace.getId());
        owner.setUserId(ownerId);
        owner.setRole("OWNER");
        owner.setCreatedAt(utc(now));
        owner.setUpdatedAt(utc(now));
        memberMapper.insert(owner);
        return new WorkspaceView(workspace.getId(), name, slug, workspace.getStatus(), "OWNER", now);
    }

    public List<WorkspaceView> findActiveByUserId(long userId) {
        return memberMapper.selectActiveByUserId(userId).stream().map(this::toView).toList();
    }

    @Override
    public Optional<WorkspaceView> findActiveMembership(long workspaceId, long userId) {
        return Optional.ofNullable(memberMapper.selectActiveMembership(workspaceId, userId))
                .map(this::toView);
    }

    /** 返回 false 时调用方按空间不可访问处理，不能继续创建邀请或修改成员。 */
    public boolean lockActiveById(long workspaceId) {
        return workspaceMapper.lockActiveById(workspaceId) != null;
    }

    /** 读取有效成员并加行锁；调用前必须先执行 lockActiveById。 */
    public Optional<WorkspaceMemberView> findActiveMemberForUpdate(long workspaceId, long userId) {
        return Optional.ofNullable(memberMapper.selectActiveMemberForUpdate(workspaceId, userId))
                .map(WorkspaceRepository::toMemberView);
    }

    /** 接受邀请时创建新成员或恢复软删除记录，唯一索引防止同一用户出现多行。 */
    public WorkspaceMemberView upsertMember(long workspaceId, long userId, String role, Instant now) {
        memberMapper.upsert(workspaceId, userId, role, utc(now));
        return findActiveMemberForUpdate(workspaceId, userId)
                .orElseThrow(() -> new IllegalStateException("空间成员 upsert 后无法读取有效记录"));
    }

    public Optional<WorkspaceMemberView> updateMemberRole(long workspaceId, long userId, String role, Instant now) {
        int updated = memberMapper.update(null, new LambdaUpdateWrapper<WorkspaceMemberEntity>()
                .eq(WorkspaceMemberEntity::getWorkspaceId, workspaceId)
                .eq(WorkspaceMemberEntity::getUserId, userId)
                .isNull(WorkspaceMemberEntity::getDeletedAt)
                .set(WorkspaceMemberEntity::getRole, role)
                .set(WorkspaceMemberEntity::getUpdatedAt, utc(now)));
        return updated == 1 ? findActiveMemberForUpdate(workspaceId, userId) : Optional.empty();
    }

    public int softDeleteMember(long workspaceId, long userId, Instant now) {
        return memberMapper.update(null, new LambdaUpdateWrapper<WorkspaceMemberEntity>()
                .eq(WorkspaceMemberEntity::getWorkspaceId, workspaceId)
                .eq(WorkspaceMemberEntity::getUserId, userId)
                .isNull(WorkspaceMemberEntity::getDeletedAt)
                .set(WorkspaceMemberEntity::getDeletedAt, utc(now))
                .set(WorkspaceMemberEntity::getUpdatedAt, utc(now)));
    }

    private WorkspaceView toView(WorkspaceEntity entity) {
        return new WorkspaceView(entity.getId(), entity.getName(), entity.getSlug(), entity.getStatus(),
                entity.getRole(), instant(entity.getCreatedAt()));
    }

    private static WorkspaceMemberView toMemberView(WorkspaceMemberEntity entity) {
        return new WorkspaceMemberView(entity.getWorkspaceId(), entity.getUserId(), entity.getRole(),
                instant(entity.getCreatedAt()), instant(entity.getUpdatedAt()));
    }

    private static Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
