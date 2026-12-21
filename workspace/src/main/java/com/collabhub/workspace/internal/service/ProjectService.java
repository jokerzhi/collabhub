package com.collabhub.workspace.internal.service;

import com.collabhub.platform.api.PageQuery;
import com.collabhub.platform.api.PageResponse;
import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.CreateProjectRequest;
import com.collabhub.workspace.api.ProjectView;
import com.collabhub.workspace.internal.repository.ProjectRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

import static java.util.Objects.requireNonNull;

/**
 * FR-PRJ-001：在当前空间中创建、分页读取项目和读取项目详情。
 *
 * <p>空间上下文由 WorkspaceContextFilter 根据数据库成员关系建立，本类只信任其中的
 * workspaceId 和 role，不读取请求体中的租户或角色。只有 OWNER、ADMIN、MEMBER 可写；
 * 对将来新增的未知角色默认拒绝，避免新角色意外获得创建权限。
 *
 * <p>不负责：Bean Validation、HTTP 响应、项目成员和文档创建。
 *
 * @date 2026-12-21 14:23
 */
@Service
public class ProjectService {

    private static final String DEFAULT_ICON = "📁";
    private static final String DEFAULT_COLOR = "#4F46E5";

    private final ProjectRepository projects;

    public ProjectService(ProjectRepository projects) {
        this.projects = requireNonNull(projects);
    }

    /**
     * 创建项目并返回公开视图。
     *
     * @param userId 当前认证用户 ID，只来自认证上下文
     * @param request 项目展示资料，不含租户和创建者字段
     * @throws BusinessException 缺少空间时返回 400，角色只读时返回 403
     */
    @Transactional
    public ProjectView create(long userId, CreateProjectRequest request) {
        requireNonNull(request);
        WorkspaceContext context = WorkspaceContextHolder.require();
        requireWritableRole(context.role());

        String name = request.name().trim();
        String description = valueOrDefault(request.description(), "");
        String icon = valueOrDefault(request.icon(), DEFAULT_ICON);
        String color = request.color() == null
                ? DEFAULT_COLOR
                : request.color().toUpperCase(Locale.ROOT);

        return projects.insert(context.workspaceId(), userId, name, description, icon, color, Instant.now());
    }

    /**
     * 分页读取当前空间项目。
     *
     * <p>GUEST 在项目成员授权实现前得到空页，避免把空间内全部项目暴露给只读访客。
     * 对未知角色也默认返回空页；FR-PRJ-002 实现后应把 GUEST 分支替换为授权项目查询。
     */
    @Transactional(readOnly = true)
    public PageResponse<ProjectView> list(PageQuery query) {
        requireNonNull(query);
        WorkspaceContext context = WorkspaceContextHolder.require();
        return switch (context.role()) {
            case "OWNER", "ADMIN", "MEMBER" -> projects.findActivePage(context.workspaceId(), query);
            default -> new PageResponse<>(query.page(), query.size(), 0L, List.of());
        };
    }

    /**
     * 读取当前空间内的项目详情。
     *
     * <p>GUEST 与未知角色在查询数据库前就得到 404；普通成员也只能通过包含
     * workspace_id 的查询读取，因此不存在、跨空间和已删除项目共用同一种响应。
     *
     * @param rawProjectId 原始路径参数，必须是正整数
     */
    @Transactional(readOnly = true)
    public ProjectView get(String rawProjectId) {
        WorkspaceContext context = WorkspaceContextHolder.require();
        long projectId = parseProjectId(rawProjectId);
        return switch (context.role()) {
            case "OWNER", "ADMIN", "MEMBER" -> projects.findActiveById(context.workspaceId(), projectId)
                    .orElseThrow(ProjectService::projectNotFound);
            default -> throw projectNotFound();
        };
    }

    private static long parseProjectId(String rawProjectId) {
        try {
            long projectId = Long.parseLong(rawProjectId.trim());
            if (projectId < 1) {
                throw new NumberFormatException("projectId must be positive");
            }
            return projectId;
        } catch (NumberFormatException | NullPointerException ex) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "INVALID_PROJECT_ID", "项目 ID 必须是大于等于 1 的整数");
        }
    }

    private static BusinessException projectNotFound() {
        return new BusinessException(HttpStatus.NOT_FOUND,
                "PROJECT_NOT_FOUND", "项目不存在或不可访问");
    }

    private static void requireWritableRole(String role) {
        switch (role) {
            case "OWNER", "ADMIN", "MEMBER" -> {
            }
            default -> throw new BusinessException(HttpStatus.FORBIDDEN,
                    "PROJECT_CREATION_FORBIDDEN", "当前空间角色没有创建项目的权限");
        }
    }

    private static String valueOrDefault(String value, String defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? defaultValue : trimmed;
    }
}
