package com.collabhub.workspace.internal.service;

import com.collabhub.platform.api.PageQuery;
import com.collabhub.platform.api.PageResponse;
import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.project.ProjectAccess;
import com.collabhub.platform.project.ProjectAccessPort;
import com.collabhub.platform.workspace.WorkspaceContext;
import com.collabhub.platform.workspace.WorkspaceContextHolder;
import com.collabhub.workspace.api.CreateProjectRequest;
import com.collabhub.workspace.api.ProjectView;
import com.collabhub.workspace.api.UpdateProjectRequest;
import com.collabhub.workspace.internal.repository.ProjectRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

import static java.util.Objects.requireNonNull;

/**
 * FR-PRJ-001：项目创建、读取、修改、软删除与恢复。
 *
 * <p>所有写操作先通过 ProjectAccessPort 合成空间和项目角色。普通 MEMBER 与 WRITER
 * 面向内容读写，项目资料和回收站只允许 OWNER、ADMIN、MANAGER 管理。
 *
 * @date 2026-12-21 14:23
 */
@Service
public class ProjectService {

    private static final String DEFAULT_ICON = "📁";
    private static final String DEFAULT_COLOR = "#4F46E5";

    private final ProjectRepository projects;
    private final ProjectAccessPort projectAccess;

    public ProjectService(ProjectRepository projects, ProjectAccessPort projectAccess) {
        this.projects = requireNonNull(projects);
        this.projectAccess = requireNonNull(projectAccess);
    }

    @Transactional
    public ProjectView create(long userId, CreateProjectRequest request) {
        requireNonNull(request);
        WorkspaceContext context = WorkspaceContextHolder.require();
        requireCreatableRole(context.role());

        String name = request.name().trim();
        String description = valueOrDefault(request.description(), "");
        String icon = valueOrDefault(request.icon(), DEFAULT_ICON);
        String color = request.color() == null ? DEFAULT_COLOR : request.color().toUpperCase(Locale.ROOT);
        return projects.insert(context.workspaceId(), userId, name, description, icon, color, Instant.now());
    }

    @Transactional(readOnly = true)
    public PageResponse<ProjectView> list(long userId, PageQuery query) {
        requireNonNull(query);
        WorkspaceContext context = WorkspaceContextHolder.require();
        return switch (context.role()) {
            case "OWNER", "ADMIN", "MEMBER" -> projects.findActivePage(context.workspaceId(), query);
            case "GUEST" -> projects.findAuthorizedPage(context.workspaceId(), userId, query);
            default -> new PageResponse<>(query.page(), query.size(), 0L, List.of());
        };
    }

    @Transactional(readOnly = true)
    public ProjectView get(long userId, String rawProjectId) {
        WorkspaceContext context = WorkspaceContextHolder.require();
        long projectId = parseProjectId(rawProjectId);
        access(context, projectId, userId, false);
        return projects.findActiveById(context.workspaceId(), projectId)
                .orElseThrow(ProjectService::projectNotFound);
    }

    @Transactional
    public ProjectView update(long userId, String rawProjectId, UpdateProjectRequest request) {
        requireNonNull(request);
        WorkspaceContext context = WorkspaceContextHolder.require();
        long projectId = parseProjectId(rawProjectId);
        requireManager(access(context, projectId, userId, false));
        if (request.name() == null && request.description() == null
                && request.icon() == null && request.color() == null) {
            throw invalid("至少提供一个要修改的项目字段");
        }

        String name = request.name() == null ? null : request.name().trim();
        if (name != null && name.isEmpty()) {
            throw invalid("项目名称不能为空");
        }
        String description = request.description() == null ? null : request.description().trim();
        String icon = request.icon() == null ? null : valueOrDefault(request.icon(), DEFAULT_ICON);
        String color = request.color() == null ? null : request.color().toUpperCase(Locale.ROOT);
        return projects.updateActive(context.workspaceId(), projectId, name, description, icon, color, Instant.now())
                .orElseThrow(ProjectService::projectNotFound);
    }

    @Transactional
    public void delete(long userId, String rawProjectId) {
        WorkspaceContext context = WorkspaceContextHolder.require();
        long projectId = parseProjectId(rawProjectId);
        requireManager(access(context, projectId, userId, false));
        if (projects.softDeleteActive(context.workspaceId(), projectId, Instant.now()) != 1) {
            throw projectNotFound();
        }
    }

    @Transactional
    public ProjectView restore(long userId, String rawProjectId) {
        WorkspaceContext context = WorkspaceContextHolder.require();
        long projectId = parseProjectId(rawProjectId);
        requireManager(access(context, projectId, userId, true));
        return projects.restoreDeleted(context.workspaceId(), projectId, Instant.now())
                .orElseThrow(ProjectService::projectNotFound);
    }

    private ProjectAccess access(WorkspaceContext context, long projectId, long userId, boolean includeDeleted) {
        var access = includeDeleted
                ? projectAccess.findAccessIncludingDeleted(context.workspaceId(), projectId, userId)
                : projectAccess.findAccess(context.workspaceId(), projectId, userId);
        return access.orElseThrow(ProjectService::projectNotFound);
    }

    private static void requireCreatableRole(String role) {
        switch (role) {
            case "OWNER", "ADMIN", "MEMBER" -> {
            }
            default -> throw new BusinessException(HttpStatus.FORBIDDEN,
                    "PROJECT_CREATION_FORBIDDEN", "当前空间角色没有创建项目的权限");
        }
    }

    private static void requireManager(ProjectAccess access) {
        switch (access.role()) {
            case "OWNER", "ADMIN", "MANAGER" -> {
            }
            default -> throw new BusinessException(HttpStatus.FORBIDDEN,
                    "PROJECT_MANAGEMENT_FORBIDDEN", "当前角色没有管理项目的权限");
        }
    }

    private static long parseProjectId(String rawProjectId) {
        try {
            long projectId = Long.parseLong(rawProjectId.trim());
            if (projectId < 1) throw new NumberFormatException("projectId must be positive");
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

    private static BusinessException invalid(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message);
    }

    private static String valueOrDefault(String value, String defaultValue) {
        if (value == null) return defaultValue;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? defaultValue : trimmed;
    }
}
