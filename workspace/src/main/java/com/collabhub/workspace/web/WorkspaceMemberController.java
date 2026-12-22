package com.collabhub.workspace.web;

import com.collabhub.platform.security.CurrentUser;
import com.collabhub.workspace.api.TransferOwnershipRequest;
import com.collabhub.workspace.api.UpdateWorkspaceMemberRequest;
import com.collabhub.workspace.api.WorkspaceMemberView;
import com.collabhub.workspace.api.WorkspaceView;
import com.collabhub.workspace.internal.service.WorkspaceMemberService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static java.util.Objects.requireNonNull;

/**
 * 空间成员和所有权 HTTP 接口，仅完成协议转换；角色检查与事务由 Service 负责。
 *
 * @date 2026-12-22 11:15
 */
@RestController
@RequestMapping("/api/v1/workspaces")
public class WorkspaceMemberController {

    private final WorkspaceMemberService members;

    public WorkspaceMemberController(WorkspaceMemberService members) {
        this.members = requireNonNull(members);
    }

    @PatchMapping("/members/{userId}")
    public ResponseEntity<WorkspaceMemberView> changeRole(@PathVariable String userId,
                                                           @Valid @RequestBody UpdateWorkspaceMemberRequest request,
                                                           @AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(members.changeRole(user.id(), userId, request));
    }

    @DeleteMapping("/members/{userId}")
    public ResponseEntity<Void> remove(@PathVariable String userId,
                                       @AuthenticationPrincipal CurrentUser user) {
        members.remove(user.id(), userId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/ownership")
    public ResponseEntity<WorkspaceView> transfer(@Valid @RequestBody TransferOwnershipRequest request,
                                                   @AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(members.transferOwnership(user.id(), request));
    }
}
