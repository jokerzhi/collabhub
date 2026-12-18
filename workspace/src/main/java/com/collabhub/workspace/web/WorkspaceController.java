package com.collabhub.workspace.web;

import com.collabhub.platform.security.CurrentUser;
import com.collabhub.workspace.api.CreateWorkspaceRequest;
import com.collabhub.workspace.api.WorkspaceView;
import com.collabhub.workspace.internal.service.WorkspaceService;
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
 * 工作空间模块的 HTTP 接口。
 *
 * <p>Controller 只负责参数校验、读取认证用户和拼接 201 Location；空间创建与成员写入
 * 都由 WorkspaceService 完成。未登录请求由 Spring Security 在进入本类之前拒绝。
 */
@RestController
@RequestMapping("/api/v1/workspaces")
public class WorkspaceController {

    private final WorkspaceService workspaces;

    public WorkspaceController(WorkspaceService workspaces) {
        this.workspaces = requireNonNull(workspaces);
    }

    /**
     * FR-WS-001 创建工作空间。
     *
     * @param request     只包含名称；slug、状态和创建者均由服务端决定
     * @param currentUser 已认证用户，自动成为新空间 OWNER
     * @return 201、空间视图和指向新资源的 Location 头
     */
    @PostMapping
    public ResponseEntity<WorkspaceView> create(@Valid @RequestBody CreateWorkspaceRequest request,
                                                @AuthenticationPrincipal CurrentUser currentUser) {
        WorkspaceView workspace = workspaces.create(request.name(), currentUser.id());
        return ResponseEntity.created(URI.create("/api/v1/workspaces/" + workspace.id())).body(workspace);
    }
}
