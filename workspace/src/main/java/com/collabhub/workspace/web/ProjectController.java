package com.collabhub.workspace.web;

import com.collabhub.platform.security.CurrentUser;
import com.collabhub.workspace.api.CreateProjectRequest;
import com.collabhub.workspace.api.ProjectView;
import com.collabhub.workspace.internal.service.ProjectService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

import static java.util.Objects.requireNonNull;

/**
 * 项目资源的 HTTP 接口。
 *
 * <p>控制器只负责 Bean Validation、读取认证用户和组装 201 响应。项目必须属于
 * X-Workspace-Id 指定的当前空间，具体校验和写入全部由 ProjectService 完成。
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
