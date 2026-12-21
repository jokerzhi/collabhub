package com.collabhub.workspace.web;

import com.collabhub.platform.security.CurrentUser;
import com.collabhub.workspace.api.ProjectMemberView;
import com.collabhub.workspace.api.UpdateProjectMemberRequest;
import com.collabhub.workspace.internal.service.ProjectMemberService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static java.util.Objects.requireNonNull;

/**
 * M2-12 项目成员 HTTP 接口。
 *
 * @date 2026-12-21 15:32
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/members")
public class ProjectMemberController {

    private final ProjectMemberService members;

    public ProjectMemberController(ProjectMemberService members) {
        this.members = requireNonNull(members);
    }

    @GetMapping
    public ResponseEntity<List<ProjectMemberView>> list(@PathVariable String projectId,
                                                        @AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(members.list(user.id(), projectId));
    }

    @PutMapping("/{userId}")
    public ResponseEntity<ProjectMemberView> put(@PathVariable String projectId,
                                                 @PathVariable long userId,
                                                 @Valid @RequestBody UpdateProjectMemberRequest request,
                                                 @AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(members.put(user.id(), projectId, userId, request));
    }

    @DeleteMapping("/{userId}")
    public ResponseEntity<Void> remove(@PathVariable String projectId,
                                       @PathVariable long userId,
                                       @AuthenticationPrincipal CurrentUser user) {
        members.remove(user.id(), projectId, userId);
        return ResponseEntity.noContent().build();
    }
}
