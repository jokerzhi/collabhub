package com.collabhub.workspace.web;

import com.collabhub.platform.security.CurrentUser;
import com.collabhub.workspace.api.CreateWorkspaceRequest;
import com.collabhub.workspace.api.WorkspaceView;
import com.collabhub.workspace.internal.service.WorkspaceService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

import static java.util.Objects.requireNonNull;

/**
 * 工作空间模块的 HTTP 接口。
 *
 * <p>Controller 只负责参数校验、读取认证用户和拼接 201 Location；空间创建与成员写入
 * 都由 WorkspaceService 完成。未登录请求由 Spring Security 在进入本类之前拒绝。
 *
 * @date 2026-12-18 15:23
 */
@RestController
@RequestMapping("/api/v1/workspaces")
public class WorkspaceController {

    private final WorkspaceService workspaces;

    public WorkspaceController(WorkspaceService workspaces) {
        this.workspaces = requireNonNull(workspaces);
    }

    /** FR-WS-002：返回当前用户可加入的空间列表，供前端空间切换器使用。 */
    @GetMapping
    public ResponseEntity<List<WorkspaceView>> listMine(@AuthenticationPrincipal CurrentUser currentUser) {
        return ResponseEntity.ok(workspaces.listMine(currentUser.id()));
    }

    /**
     * FR-WS-002：读取当前选择的空间。
     *
     * <p>客户端在请求头 X-Workspace-Id 中保存并传递选择；WorkspaceContextFilter 已校验成员关系。
     * 未携带请求头返回 400，非成员返回 404。
     */
    @GetMapping("/current")
    public ResponseEntity<WorkspaceView> current(@AuthenticationPrincipal CurrentUser currentUser) {
        return ResponseEntity.ok(workspaces.current(currentUser.id()));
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
