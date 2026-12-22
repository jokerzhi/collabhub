package com.collabhub.workspace.internal.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.collabhub.workspace.internal.entity.WorkspaceInvitationEntity;
import com.collabhub.workspace.internal.mapper.WorkspaceInvitationMapper;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * 空间邀请持久化适配层，负责实体转换和 UTC 时间互转。
 * 待处理邀请查询必须与创建处于同一个空间锁事务中；本类不负责权限和邮件投递。
 *
 * @date 2026-12-22 11:15
 */
@Repository
public class WorkspaceInvitationRepository {

    private final WorkspaceInvitationMapper mapper;

    public WorkspaceInvitationRepository(WorkspaceInvitationMapper mapper) {
        this.mapper = requireNonNull(mapper);
    }

    /** 查询未过期、未接受、未撤销的重复邀请；调用前必须锁定空间根记录。 */
    public Optional<WorkspaceInvitationSnapshot> findPending(long workspaceId, String email, Instant now) {
        WorkspaceInvitationEntity entity = mapper.selectOne(new LambdaQueryWrapper<WorkspaceInvitationEntity>()
                .eq(WorkspaceInvitationEntity::getWorkspaceId, workspaceId)
                .eq(WorkspaceInvitationEntity::getEmail, email)
                .isNull(WorkspaceInvitationEntity::getAcceptedAt)
                .isNull(WorkspaceInvitationEntity::getRevokedAt)
                .gt(WorkspaceInvitationEntity::getExpiresAt, utc(now))
                .orderByDesc(WorkspaceInvitationEntity::getId)
                .last("LIMIT 1"));
        return Optional.ofNullable(entity).map(WorkspaceInvitationRepository::toSnapshot);
    }

    /** 插入新邀请并返回包含数据库自增 ID 的快照。 */
    public WorkspaceInvitationSnapshot insert(long workspaceId, String email, String role, String tokenHash,
                                               long invitedBy, Instant expiresAt, Instant now) {
        WorkspaceInvitationEntity entity = new WorkspaceInvitationEntity();
        entity.setWorkspaceId(workspaceId);
        entity.setEmail(email);
        entity.setRole(role);
        entity.setInvitedBy(invitedBy);
        entity.setTokenHash(tokenHash);
        entity.setExpiresAt(utc(expiresAt));
        entity.setCreatedAt(utc(now));
        entity.setUpdatedAt(utc(now));
        mapper.insert(entity);
        if (entity.getId() == null) {
            throw new IllegalStateException("插入 workspace_invitation 后没有拿到自增主键");
        }
        return toSnapshot(entity);
    }

    /** 接受邀请时锁定令牌记录，防止两个请求同时消费同一链接。 */
    public Optional<WorkspaceInvitationSnapshot> findByHashForUpdate(String tokenHash) {
        return Optional.ofNullable(mapper.selectByHashForUpdate(tokenHash))
                .map(WorkspaceInvitationRepository::toSnapshot);
    }

    public boolean consume(long id, Instant now) {
        return mapper.consume(id, utc(now)) == 1;
    }

    /** 邮件投递失败后撤销记录，后续相同邀请请求可以重新签发。 */
    public void revoke(long id, Instant now) {
        mapper.revoke(id, utc(now));
    }

    private static WorkspaceInvitationSnapshot toSnapshot(WorkspaceInvitationEntity e) {
        return new WorkspaceInvitationSnapshot(e.getId(), e.getWorkspaceId(), e.getEmail(), e.getRole(),
                e.getTokenHash(), e.getInvitedBy(), instant(e.getExpiresAt()), instant(e.getAcceptedAt()),
                instant(e.getRevokedAt()), instant(e.getCreatedAt()), instant(e.getUpdatedAt()));
    }

    private static LocalDateTime utc(Instant value) {
        return LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    /** 邀请完整读模型仅留在 internal 包；Web 响应会丢弃 tokenHash 等内部字段。 */
    public record WorkspaceInvitationSnapshot(
            Long id,
            Long workspaceId,
            String email,
            String role,
            String tokenHash,
            Long invitedBy,
            Instant expiresAt,
            Instant acceptedAt,
            Instant revokedAt,
            Instant createdAt,
            Instant updatedAt
    ) {
    }
}
