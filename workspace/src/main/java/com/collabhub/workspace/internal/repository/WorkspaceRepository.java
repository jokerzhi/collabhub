package com.collabhub.workspace.internal.repository;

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
 *
 * <p>一次创建必须同时写空间根记录和 OWNER 成员记录；调用方 Service 用事务包住这两个写入。
 * MyBatis 实体、主键回填和 UTC 时间转换都留在本类，不向 Service 暴露框架类型。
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

    /**
     * 写入空间及其第一个 OWNER 成员。
     *
     * @return 创建后的公开视图，role 固定为 OWNER
     * @throws IllegalStateException 数据库驱动没有回填空间自增主键
     */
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

    /** 返回当前用户所有有效空间，不包含已移出或已软删除的成员记录。 */
    public List<WorkspaceView> findActiveByUserId(long userId) {
        return memberMapper.selectActiveByUserId(userId).stream().map(this::toView).toList();
    }

    /**
     * 查询指定用户在一个空间中的有效成员关系。
     * 查询不到时调用方统一返回 404，不能借此区分空间不存在与无权限。
     */
    @Override
    public Optional<WorkspaceView> findActiveMembership(long workspaceId, long userId) {
        return Optional.ofNullable(memberMapper.selectActiveMembership(workspaceId, userId))
                .map(this::toView);
    }

    private WorkspaceView toView(WorkspaceEntity entity) {
        return new WorkspaceView(entity.getId(), entity.getName(), entity.getSlug(), entity.getStatus(),
                entity.getRole(), instant(entity.getCreatedAt()));
    }

    private static Instant instant(LocalDateTime value) {
        return value.toInstant(ZoneOffset.UTC);
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
