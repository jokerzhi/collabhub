package com.collabhub.workspace.web;

import com.collabhub.platform.api.PageQuery;
import com.collabhub.platform.api.PageResponse;
import com.collabhub.platform.security.CurrentUser;
import com.collabhub.workspace.api.CreateProjectRequest;
import com.collabhub.workspace.api.ProjectView;
import com.collabhub.workspace.api.UpdateProjectRequest;
import com.collabhub.workspace.internal.service.ProjectService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

import static java.util.Objects.requireNonNull;

/**
 * 项目资源 HTTP 接口，空间与权限判断全部由 Service 完成。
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

    @GetMapping
    public ResponseEntity<PageResponse<ProjectView>> list(
            @RequestParam(defaultValue = "1") String page,
            @RequestParam(defaultValue = "20") String size,
            @AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(projects.list(user.id(), PageQuery.parse(page, size)));
    }

    @GetMapping("/{projectId}")
    public ResponseEntity<ProjectView> get(@PathVariable String projectId,
                                           @AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(projects.get(user.id(), projectId));
    }

    @PostMapping
    public ResponseEntity<ProjectView> create(@Valid @RequestBody CreateProjectRequest request,
                                              @AuthenticationPrincipal CurrentUser user) {
        ProjectView project = projects.create(user.id(), request);
        return ResponseEntity.created(URI.create("/api/v1/projects/" + project.id())).body(project);
    }

    @PatchMapping("/{projectId}")
    public ResponseEntity<ProjectView> update(@PathVariable String projectId,
                                              @Valid @RequestBody UpdateProjectRequest request,
                                              @AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(projects.update(user.id(), projectId, request));
    }

    @DeleteMapping("/{projectId}")
    public ResponseEntity<Void> delete(@PathVariable String projectId,
                                       @AuthenticationPrincipal CurrentUser user) {
        projects.delete(user.id(), projectId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{projectId}/restore")
    public ResponseEntity<ProjectView> restore(@PathVariable String projectId,
                                               @AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(projects.restore(user.id(), projectId));
    }
}
