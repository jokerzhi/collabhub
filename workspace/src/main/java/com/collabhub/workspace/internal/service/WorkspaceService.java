package com.collabhub.workspace.internal.service;

import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.WorkspaceView;
import com.collabhub.workspace.internal.domain.WorkspaceSlug;
import com.collabhub.workspace.internal.repository.WorkspaceRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

import static java.util.Objects.requireNonNull;

/**
 * FR-WS-001：创建空间并把创建者设为 OWNER。
 *
 * <p>事务覆盖空间与成员两次写入，避免出现“空间已建但创建者不是成员”的半成品。
 * slug 使用随机后缀，数据库唯一索引负责最终兜底；理论上的碰撞会返回 409，
 * 不采用“先 SELECT 再 INSERT”这种并发下不可靠的查重方式。
 *
 * @date 2026-12-18 15:23
 */
@Service
public class WorkspaceService {

    private final WorkspaceRepository workspaces;

    public WorkspaceService(WorkspaceRepository workspaces) {
        this.workspaces = requireNonNull(workspaces);
    }

    /**
     * 创建一个新的 ACTIVE 空间。
     *
     * @param rawName 原始名称；进入持久层前统一去掉首尾空白
     * @param ownerId 当前认证用户 ID，由认证过滤器提供，不能由请求体指定
     * @return 创建后的空间，调用者角色为 OWNER
     * @throws BusinessException slug 发生唯一索引冲突时返回 409
     */
    @Transactional
    public WorkspaceView create(String rawName, long ownerId) {
        String name = rawName.trim();
        String slug = WorkspaceSlug.generate(name);

        try {
            return workspaces.insertWithOwner(name, slug, ownerId, Instant.now());
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "WORKSPACE_SLUG_CONFLICT", "空间标识生成冲突，请重试");
        }
    }

    /** 返回当前用户加入的全部有效空间；这是空间切换器的候选列表。 */
    @Transactional(readOnly = true)
    public List<WorkspaceView> listMine(long userId) {
        return workspaces.findActiveByUserId(userId);
    }

    /**
     * 返回当前请求选择的空间。
     *
     * <p>过滤器已经完成一次成员校验；这里再次按当前用户读取公开视图，确保响应包含最新资料，
     * 且任何一侧被软删除时仍统一返回 404。
     */
    @Transactional(readOnly = true)
    public WorkspaceView current(long userId) {
        WorkspaceContext context = WorkspaceContextHolder.require();
        return workspaces.findActiveMembership(context.workspaceId(), userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND,
                        "WORKSPACE_NOT_FOUND", "空间不存在或不可访问"));
    }
}
