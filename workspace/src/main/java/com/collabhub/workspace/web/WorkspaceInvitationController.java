package com.collabhub.workspace.web;

import com.collabhub.platform.security.CurrentUser;
import com.collabhub.workspace.api.AcceptInvitationRequest;
import com.collabhub.workspace.api.InviteMemberRequest;
import com.collabhub.workspace.api.WorkspaceInvitationView;
import com.collabhub.workspace.api.WorkspaceMemberView;
import com.collabhub.workspace.internal.service.WorkspaceInvitationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static java.util.Objects.requireNonNull;

/**
 * 空间邀请 HTTP 接口。创建使用当前空间头；接受只依赖 Bearer 和令牌，
 * 因为接受者在加入前还不是目标空间成员，不能通过空间成员过滤器。
 *
 * @date 2026-12-22 11:15
 */
@RestController
@RequestMapping("/api/v1/workspaces/invitations")
public class WorkspaceInvitationController {

    private final WorkspaceInvitationService invitations;

    public WorkspaceInvitationController(WorkspaceInvitationService invitations) {
        this.invitations = requireNonNull(invitations);
    }

    @PostMapping
    public ResponseEntity<WorkspaceInvitationView> invite(@Valid @RequestBody InviteMemberRequest request,
                                                           @AuthenticationPrincipal CurrentUser user) {
        WorkspaceInvitationService.InvitationResult result = invitations.invite(user.id(), request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.invitation());
    }

    @PostMapping("/accept")
    public ResponseEntity<WorkspaceMemberView> accept(@Valid @RequestBody AcceptInvitationRequest request,
                                                       @AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(invitations.accept(user.id(), request));
    }
}
