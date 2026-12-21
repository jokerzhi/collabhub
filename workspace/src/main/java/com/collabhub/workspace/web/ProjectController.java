package com.collabhub.workspace.web;

import com.collabhub.platform.api.PageQuery;
import com.collabhub.platform.api.PageResponse;
import com.collabhub.platform.security.CurrentUser;
import com.collabhub.workspace.api.CreateProjectRequest;
import com.collabhub.workspace.api.ProjectView;
import com.collabhub.workspace.internal.service.ProjectService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

import static java.util.Objects.requireNonNull;

/**
 * 项目资源的 HTTP 接口。
 *
 * <p>控制器只负责参数解析、Bean Validation、读取认证用户和组装响应。项目必须属于
 * X-Workspace-Id 指定的当前空间，具体校验和持久化全部由 ProjectService 完成。
 *
 * @date 2026-12-21 14:23
 */
@RestController
@RequestMapping("/api/v1/projects")
public class ProjectController {

    private final ProjectService projects;

    public ProjectController(ProjectService projects) {
        this.projects = requireNonNull(projects);
    }

    /**
     * FR-PRJ-001：分页读取当前空间项目。
     *
     * @param page 从 1 开始的页码，默认 1
     * @param size 每页数量，默认 20，最大 100
     * @return 统一 page、size、total、records 分页结构
     */
    @GetMapping
    public ResponseEntity<PageResponse<ProjectView>> list(
            @RequestParam(defaultValue = "1") String page,
            @RequestParam(defaultValue = "20") String size) {
        return ResponseEntity.ok(projects.list(PageQuery.parse(page, size)));
    }

    /**
     * M2-11：读取当前空间内的项目详情。
     *
     * @param projectId 正整数项目 ID；不存在、跨空间和已删除项目统一返回 404
     * @return 项目公开视图
     */
    @GetMapping("/{projectId}")
    public ResponseEntity<ProjectView> get(@PathVariable String projectId) {
        return ResponseEntity.ok(projects.get(projectId));
    }

    /**
     * FR-PRJ-001：在当前空间创建项目。
     *
     * @param request 项目名称、描述、图标和颜色
     * @param currentUser 当前认证用户，作为 createdBy
     * @return 201、项目公开视图和新资源 Location
     */
    @PostMapping
    public ResponseEntity<ProjectView> create(@Valid @RequestBody CreateProjectRequest request,
                                              @AuthenticationPrincipal CurrentUser currentUser) {
        ProjectView project = projects.create(currentUser.id(), request);
        return ResponseEntity.created(URI.create("/api/v1/projects/" + project.id())).body(project);
    }
}
