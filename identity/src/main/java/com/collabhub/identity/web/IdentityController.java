package com.collabhub.identity.web;

import com.collabhub.identity.api.ChangePasswordRequest;
import com.collabhub.identity.api.EmailVerificationRequest;
import com.collabhub.identity.api.EmailVerificationResponse;
import com.collabhub.identity.api.LoginRequest;
import com.collabhub.identity.api.LoginResponse;
import com.collabhub.identity.api.PasswordResetConfirmRequest;
import com.collabhub.identity.api.PasswordResetRequest;
import com.collabhub.identity.api.PasswordResetResponse;
import com.collabhub.identity.api.RegisterRequest;
import com.collabhub.identity.api.RefreshSessionRequest;
import com.collabhub.identity.api.ResendEmailRequest;
import com.collabhub.identity.api.UserView;
import com.collabhub.identity.internal.service.ChangePasswordService;
import com.collabhub.identity.internal.service.ClientInfo;
import com.collabhub.identity.internal.service.EmailVerificationService;
import com.collabhub.identity.internal.service.LoginService;
import com.collabhub.identity.internal.service.LogoutService;
import com.collabhub.identity.internal.service.PasswordResetService;
import com.collabhub.identity.internal.service.RefreshSessionService;
import com.collabhub.identity.internal.service.RegistrationService;
import com.collabhub.identity.internal.security.JwtTokenIssuer;
import com.collabhub.platform.error.BusinessException;
import com.collabhub.platform.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * 身份模块的 HTTP 接口。
 *
 * <p>路径带模块前缀 {@code /api/v1/identity/}，而不是直接 {@code /api/v1/users}。
 * 理由：模块是代码的所有者，接口路径跟着模块走，将来一眼能看出某个接口归谁维护；
 * 也避免了 identity 和 workspace 都想用 {@code /users} 这种冲突。
 *
 * <p>控制器只做三件事：接参数、调 Service、拼响应码。业务逻辑一行都不在这里。
 *
 * <p><b>为什么登录用 {@code /sessions} 而不是 {@code /login}：</b>
 * 登录的本质是"创建一个会话"，登出是"删除一个会话"，
 * 用资源风格的路径，后面加 {@code DELETE /sessions/{id}} 吊销设备和
 * {@code GET /sessions} 查看登录设备都很自然。
 *
 * @date 2026-10-25 15:54
 */
@RestController
@RequestMapping("/api/v1/identity")
public class IdentityController {

    private final RegistrationService registrationService;
    private final LoginService loginService;
    private final RefreshSessionService refreshSessionService;
    private final ChangePasswordService changePasswordService;
    private final EmailVerificationService emailVerificationService;
    private final LogoutService logoutService;
    private final PasswordResetService passwordResetService;

    public IdentityController(RegistrationService registrationService,
                              LoginService loginService,
                              RefreshSessionService refreshSessionService,
                              ChangePasswordService changePasswordService,
                              EmailVerificationService emailVerificationService,
                              LogoutService logoutService,
                              PasswordResetService passwordResetService) {
        this.registrationService = registrationService;
        this.loginService = loginService;
        this.refreshSessionService = refreshSessionService;
        this.changePasswordService = changePasswordService;
        this.emailVerificationService = emailVerificationService;
        this.logoutService = logoutService;
        this.passwordResetService = passwordResetService;
    }

    /**
     * 注册新用户。
     *
     * <p>成功返回 201 + {@code Location} 头，符合 REST 语义：新资源被创建时
     * 应该告诉调用方它在哪里。失败时错误格式由全局异常处理器统一产出（RFC 9457）。
     *
     * @param request 注册信息，校验失败会由全局处理器转成 400 + 字段级错误
     * @return 新建的用户视图（不含任何密码信息）
     */
    @PostMapping("/users")
    public ResponseEntity<UserView> register(@Valid @RequestBody RegisterRequest request) {
        UserView user = registrationService.register(request);
        return ResponseEntity
                .created(URI.create("/api/v1/identity/users/" + user.id()))
                .body(user);
    }

    /**
     * 登录，创建会话。
     *
     * <p>成功返回 200 + 双令牌。失败时：
     * <ul>
     *   <li>401 {@code INVALID_CREDENTIALS} —— 邮箱不存在或密码错误（两者不区分）</li>
     *   <li>429 {@code ACCOUNT_LOCKED} —— 连续失败达阈值，账号临时锁定</li>
     *   <li>403 {@code ACCOUNT_DISABLED} —— 账号被封禁或已注销</li>
     * </ul>
     *
     * @param request 邮箱 + 密码
     * @param http    用来取 IP 和 UA，仅写入会话记录供展示
     * @return 双令牌
     */
    @PostMapping("/sessions")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request,
                                               HttpServletRequest http) {
        ClientInfo client = new ClientInfo(clientIp(http), http.getHeader("User-Agent"));
        return ResponseEntity.ok(loginService.login(request, client));
    }

    /**
     * FR-AUTH-004：一次性刷新令牌轮换。
     *
     * <p>该接口不需要 Authorization 头，客户端只提交 refresh token。每次成功都会使旧
     * refresh token 失效；如果旧令牌被再次使用，该用户的全部会话都会被吊销。
     *
     * @param request 客户端保存的 refresh token 原文
     * @return 与登录响应一致的新双令牌和用户信息
     */
    @PostMapping("/sessions/refresh")
    public ResponseEntity<LoginResponse> refresh(@Valid @RequestBody RefreshSessionRequest request) {
        return ResponseEntity.ok(refreshSessionService.refresh(request));
    }

    /** FR-AUTH-002：消费一次性验证令牌并激活账号。 */
    @PostMapping("/email-verification/confirm")
    public ResponseEntity<EmailVerificationResponse> confirmEmail(
            @Valid @RequestBody EmailVerificationRequest request) {
        return ResponseEntity.ok(emailVerificationService.confirm(request.token()));
    }

    /** FR-AUTH-002：受理重发；未知和已验证邮箱使用相同响应，防止账号枚举。 */
    @PostMapping("/email-verification/resend")
    public ResponseEntity<EmailVerificationResponse> resendEmail(
            @Valid @RequestBody ResendEmailRequest request) {
        return ResponseEntity.accepted().body(emailVerificationService.resend(request.email()));
    }

    /**
     * 读取当前 access token 对应的用户。
     *
     * <p>用户对象由 BearerTokenAuthenticationFilter 在每次请求时从数据库重新加载，
     * 因此注销或封禁会立即生效。Controller 不解析令牌，也不直接访问 Repository。
     *
     * @param currentUser 已通过认证的用户；未认证请求由安全过滤器链直接返回 401
     * @return 不含密码哈希等内部字段的用户视图
     */
    @GetMapping("/users/me")
    public ResponseEntity<UserView> currentUser(@AuthenticationPrincipal CurrentUser currentUser) {
        return ResponseEntity.ok(new UserView(currentUser.id(), currentUser.email(),
                currentUser.displayName(), currentUser.status(), currentUser.createdAt()));
    }

    /**
     * FR-AUTH-006：当前用户修改密码。
     *
     * <p>会话 ID 来自已经验签并查询数据库确认有效的 access token，客户端不能在请求体中
     * 指定要保留的会话。成功返回 204，其他设备的双令牌立即失效。
     *
     * @param currentUser 当前认证用户及其会话
     * @param request 旧密码和新密码
     * @return 无响应体的 204
     */
    @PostMapping("/users/me/password")
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal CurrentUser currentUser,
                                               @Valid @RequestBody ChangePasswordRequest request) {
        changePasswordService.changePassword(currentUser.id(), currentUser.sessionId(), request);
        return ResponseEntity.noContent().build();
    }

    /**
     * FR-AUTH-005：当前设备登出。jti/exp 来自认证过滤器写入的 details，不信任请求体。
     *
     * @param authentication 当前 Spring Security 认证对象
     * @return 204；Redis 写失败时不执行数据库吊销
     */
    @DeleteMapping("/sessions/current")
    public ResponseEntity<Void> logoutCurrent(Authentication authentication) {
        CurrentUser user = (CurrentUser) authentication.getPrincipal();
        if (!(authentication.getDetails() instanceof JwtTokenIssuer.AccessTokenClaims claims)) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "INVALID_ACCESS_TOKEN", "访问令牌缺少会话声明");
        }
        logoutService.logoutCurrent(user.id(), user.sessionId(), claims);
        return ResponseEntity.noContent().build();
    }

    /** FR-AUTH-005：吊销当前用户全部有效会话，成功返回 204。 */
    @DeleteMapping("/sessions")
    public ResponseEntity<Void> logoutAll(@AuthenticationPrincipal CurrentUser currentUser) {
        logoutService.logoutAll(currentUser.id());
        return ResponseEntity.noContent().build();
    }

    /** FR-AUTH-007：受理密码重置邮件；所有账号状态统一返回 202，防止账号枚举。 */
    @PostMapping("/password-reset/requests")
    public ResponseEntity<PasswordResetResponse> requestPasswordReset(
            @Valid @RequestBody PasswordResetRequest request) {
        return ResponseEntity.accepted().body(passwordResetService.request(request));
    }

    /** FR-AUTH-007：消费一次性令牌、更新密码并吊销全部会话，成功返回 204。 */
    @PostMapping("/password-reset/confirm")
    public ResponseEntity<Void> confirmPasswordReset(@Valid @RequestBody PasswordResetConfirmRequest request) {
        passwordResetService.confirm(request);
        return ResponseEntity.noContent().build();
    }
    /**
     * 取客户端 IP。
     *
     * <p>{@code X-Forwarded-For} 是客户端可以随便伪造的，所以这个值<b>只用于展示</b>
     * （"登录设备"列表），绝不能用来做访问控制或风控决策。
     * 取第一个地址是因为它是"最初的客户端"，后面的都是代理链。
     */
    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
