# M2 十批次收尾 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 从 M2-11 出发，在 10 个可独立测试和提交的批次内完成 M2 API，并跑通两名用户的注册、空间、项目、文档、附件与审计全链路。

**Architecture:** 保持模块化单体和现有 `Service → Repository → Mapper → DB` 边界。SMTP、Redis、MinIO 都在本机以原生进程或 WSL2 运行，不把 Docker 作为本地依赖；CI 继续执行 Testcontainers。每批先定义接口契约，再以失败测试驱动实现，最后执行真实 HTTP 和基础设施验收。

**Tech Stack:** JDK 25、Spring Boot 3.5.16、MySQL 8.0.35、MyBatis-Plus 3.5.18、Flyway、Spring Security、JUnit 5、Testcontainers、Redis 7.4、SMTP、MinIO。

## Global Constraints

- 每批必须对应本文指定的需求编号，提交信息使用 `feat(<编号>): <说明>`。
- 所有代码提交直接在 main 分支完成，不创建功能分支或 worktree，不做分支合并。
- 每批先写 `*Test` 和 `*IT`，运行并确认因功能缺失失败后才能写生产代码。
- 每批必须执行 `JAVA_HOME='D:\工具\jdk-25.0.5.1+2' ./mvnw.cmd test`，全部测试通过后才能提交。
- 所有数据库结构变更只新增 Flyway 脚本；已执行的 V1001、V1002、V2001、V2002 不得修改。
- 错误继续使用 RFC 9457；跨空间资源访问返回 404；分页继续使用 `PageQuery` / `PageResponse`。
- 新建顶层类型必须带 `@date yyyy-MM-dd HH:mm`；Controller 不得直接访问 Repository 或 Mapper。
- 每批同步 README、AGENTS、接口契约和排障文档，提交、推送并核对远程 hash。
- M2 只交付 API。浏览器两秒防抖、localStorage 离线缓存和评论界面属于 M3；本计划验证其服务端保存、重放、合并和挂载契约。

---

### Task 1（M2-12）: 完成项目 CRUD 与项目成员

**需求：** FR-PRJ-001、FR-PRJ-002、FR-WS-009。

**Files:**
- Create: `platform/src/main/java/com/collabhub/platform/project/ProjectAccessPort.java`
- Create: `platform/src/main/java/com/collabhub/platform/project/ProjectAccess.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/internal/service/ProjectAccessAdapter.java`
- Create: `workspace/src/main/resources/db/migration/V2003__workspace_create_project_member.sql`
- Create: `workspace/src/main/java/com/collabhub/workspace/api/UpdateProjectRequest.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/api/ProjectMemberView.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/api/UpdateProjectMemberRequest.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/internal/entity/ProjectMemberEntity.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/internal/mapper/ProjectMemberMapper.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/internal/repository/ProjectMemberRepository.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/internal/service/ProjectMemberService.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/web/ProjectMemberController.java`
- Modify: `ProjectService`、`ProjectRepository`、`ProjectController`
- Test: `ProjectServiceTest`、`ProjectMemberServiceTest`、`UpdateProjectIT`、`ProjectMemberIT`

**Interfaces:**
- Consumes: 当前 `WorkspaceContext(workspaceId, role)`、`ProjectView` 和现有项目表。
- Produces: `ProjectService.update(String projectId, UpdateProjectRequest)`、`delete(String projectId)`、`restore(String projectId)`；`ProjectMemberService` 提供成员列表、`putMember` 和 `removeMember`。`ProjectAccessPort.findAccess(long workspaceId, long projectId, long userId)` 返回 `Optional<ProjectAccess>`；`ProjectAccess` 字段固定为 `workspaceId / projectId / role`，供 document/file 在不 import workspace 的情况下校验项目权限。

- [x] **Step 1: 固定契约并写失败测试**

接口固定为 `PATCH /api/v1/projects/{id}`、`DELETE /api/v1/projects/{id}`、`POST /api/v1/projects/{id}/restore`、`GET /api/v1/projects/{id}/members`、`PUT /api/v1/projects/{id}/members/{userId}`、`DELETE /api/v1/projects/{id}/members/{userId}`。项目角色只允许 `READER / WRITER / MANAGER`；成员必须先是有效空间成员。测试覆盖修改字段、软删除、恢复原位置、非空间成员 404、OWNER/ADMIN 管理、MANAGER 管理、WRITER 只写不能管理成员、GUEST 只能读取被授权项目。

- [x] **Step 2: 运行测试并确认 RED**

Run: `./mvnw.cmd -pl workspace -am test -Dtest=ProjectServiceTest,ProjectMemberServiceTest -Dsurefire.failIfNoSpecifiedTests=false`

Expected: FAIL，原因是更新方法、项目成员类型和 Repository 方法不存在。

- [x] **Step 3: 实现迁移和最小业务链路**

`project_member` 唯一键为 `(project_id, user_id)`，角色为 `READER / WRITER / MANAGER`，带 `created_at / updated_at / deleted_at`。项目更新只修改请求中出现的字段；删除设置 `deleted_at`，恢复必须同时校验原空间仍有效。所有项目详情、列表、成员 SQL 同时限制空间、项目和软删除状态。GUEST 的项目列表和详情改为通过 `project_member` 授权读取，替换 M2-10/M2-11 的临时空列表逻辑。

- [x] **Step 4: 执行自动化和真实验收**

Run: `./mvnw.cmd test`

Expected: 全部通过。真实 HTTP 验证：OWNER 创建项目并加入第二名空间成员为 WRITER；第二名成员可读取项目、更新文档前置资源但不能管理成员；MANAGER 能改成员；删除后详情 404、列表总数减少；恢复后详情 200。直接查询 MySQL 验证角色和 `deleted_at`。

- [x] **Step 5: 文档、提交和推送**

更新项目 CRUD/成员接口契约、README、AGENTS；提交 `feat(PRJ-002): 完成项目回收站与项目成员`，推送并检查 CI `verify`。

---

### Task 2（M2-13）: SMTP 基础设施与邮箱验证

**需求：** FR-AUTH-002，提供 FR-WS-003、FR-AUTH-007 所需邮件能力。

**Files:**
- Create: `platform/src/main/java/com/collabhub/platform/identity/IdentityPort.java`
- Create: `identity/src/main/java/com/collabhub/identity/internal/service/IdentityAdapter.java`
- Create: `platform/src/main/java/com/collabhub/platform/mail/MailMessage.java`
- Create: `platform/src/main/java/com/collabhub/platform/mail/MailGateway.java`
- Create: `platform/src/main/java/com/collabhub/platform/mail/SmtpMailGateway.java`
- Create: `identity/src/main/resources/db/migration/V1003__identity_email_verification.sql`
- Create: `identity/src/main/java/com/collabhub/identity/internal/security/EmailVerificationTokenFactory.java`
- Create: `identity/src/main/java/com/collabhub/identity/internal/service/EmailVerificationService.java`
- Create: `identity/src/main/java/com/collabhub/identity/api/EmailVerificationRequest.java`
- Modify: `RegistrationService`、`IdentityController`、`SecurityConfig`、三个环境配置、`identity/pom.xml`、`platform/pom.xml`
- Test: `EmailVerificationServiceTest`、`EmailVerificationIT`

**Interfaces:**
- Consumes: 注册产生的 PENDING 用户和本地 SMTP 配置。
- Produces: `MailGateway.send(MailMessage message)`；`EmailVerificationService.sendVerification(long userId)`、`confirm(String rawToken)`、`resend(String email)`。`IdentityPort.isVerified(long userId)` 和 `findVerifiedUserId(String email)` 供 workspace 校验邀请者与接受者，避免业务模块互相 import。

- [x] **Step 1: 写邮件和令牌失败测试**

覆盖注册后产生一封验证邮件、数据库只存 SHA-256 哈希、链接 24 小时过期、确认后状态 ACTIVE、一次性令牌重放返回 410、过期返回 410、重发使旧令牌失效、响应不泄露账号是否存在。契约固定 `POST /api/v1/identity/email-verification/confirm` 和 `/resend`。

- [x] **Step 2: 确认 RED**

Run: `./mvnw.cmd -pl identity -am test -Dtest=EmailVerificationServiceTest -Dsurefire.failIfNoSpecifiedTests=false`

Expected: FAIL，邮件网关和验证服务不存在。实际以 21 个缺少新类型/方法的编译错误确认 RED；实现后 7 个业务测试通过。

- [x] **Step 3: 配置本机 Mailpit 并实现**

Mailpit v1.35.1 和运行数据放在 `D:\工具\mailpit`；SMTP 地址本机为 `127.0.0.1:1025`，Web 查看端口为 `8025`。生产只读取 `MAIL_HOST / MAIL_PORT / MAIL_USERNAME / MAIL_PASSWORD / MAIL_FROM`，验证页面地址读取 `MAIL_VERIFICATION_URL`。验证令牌使用 256 位随机数，数据库只保存哈希、过期和消费时间；邮件在注册事务提交后发送，失败保留账号和 FAILED 重试记录，不回传令牌。

- [x] **Step 4: 自动化和真实邮件验收**

Run: `./mvnw.cmd clean test`

Expected: 全部通过。实际 69 项通过。真实注册与重发均在 Mailpit 取得邮件；旧令牌和新令牌重放均返回 410，新令牌确认后 ACTIVE；25 小时前令牌返回 410；SMTP 停止时注册保留 FAILED 记录，恢复后重发并验证成功；邮件不包含密码或 access token。

- [x] **Step 5: 文档、提交和推送**

更新环境基线、邮件配置、接口契约和排障文档；提交 `feat(AUTH-002): 实现邮箱验证与 SMTP 邮件`，推送并检查 CI。

---

### Task 3（M2-14）: 空间邀请、成员管理与所有权转让

**需求：** FR-WS-003、FR-WS-004、FR-WS-005、FR-WS-009。

**Files:**
- Create: `workspace/src/main/resources/db/migration/V2004__workspace_invitation.sql`
- Create: `workspace/src/main/java/com/collabhub/workspace/api/InviteMemberRequest.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/api/AcceptInvitationRequest.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/api/WorkspaceMemberView.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/internal/service/WorkspaceInvitationService.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/internal/service/WorkspaceInvitationDeliveryService.java`
- Create: `workspace/src/main/java/com/collabhub/workspace/internal/service/WorkspaceMemberService.java`
- Modify: `WorkspaceRepository`、`WorkspaceController`
- Test: `WorkspaceInvitationServiceTest`、`WorkspaceMemberServiceTest`、`WorkspaceInvitationIT`

**Interfaces:**
- Consumes: M2-13 的 `MailGateway` 和 ACTIVE 用户。
- Produces: 邀请创建/接受、成员改角色/移除、所有权转让；项目成员任务可读取有效空间成员。

- [x] **Step 1: 写权限和一次性邀请失败测试**

契约固定 `POST /api/v1/workspaces/invitations`、`POST /api/v1/workspaces/invitations/accept`、`PATCH /api/v1/workspaces/members/{userId}`、`DELETE /api/v1/workspaces/members/{userId}`、`POST /api/v1/workspaces/ownership`。覆盖未验证用户不能邀请、仅 OWNER/ADMIN 邀请、7 天过期、一次性、重复邀请不重复发信、OWNER 不可被移除、转让后原 OWNER 变 ADMIN、非成员 404。

- [x] **Step 2: 确认 RED**

Run: `./mvnw.cmd -pl workspace -am test -Dtest=WorkspaceInvitationServiceTest,WorkspaceMemberServiceTest -Dsurefire.failIfNoSpecifiedTests=false`

Expected: FAIL，邀请和成员服务不存在。

- [x] **Step 3: 实现事务和邮件令牌**

邀请记录保存邮箱规范化值、角色、令牌哈希、7 天过期、接受时间和撤销时间；同一空间同一邮箱只允许一个待处理邀请。接受邀请、创建/恢复成员记录在同一事务提交。改角色、移除和转让必须加行锁，保证任意时刻只有一个 OWNER。

- [x] **Step 4: 自动化和双人真实验收**

Run: `./mvnw.cmd test`

Expected: 全部通过。用户 A 验证邮箱后邀请 B；B 注册、验证并接受邀请；B 可切换空间；A 将 B 设为 ADMIN，B 可邀请第三人；A 转让所有权后 A=ADMIN、B=OWNER；OWNER 移除请求返回 409。检查 Mailpit、成员表和邀请消费时间。

实际：新增 9 个邀请单测、5 个成员单测和 5 个真实 HTTP/MySQL 集成场景；完整 mvn test 共 83 项通过。本机无 Docker；同一 `WorkspaceInvitationIT` 已通过临时原生 MySQL 数据源实际执行 5 个场景并全绿，标准 Testcontainers 配置仍交由 CI 复核。原生 MySQL 已迁移至 V2004，最终构建的 Mailpit 真实验收通过重复邀请、未注册用户接受、重放 410、ADMIN 邀请、转让、OWNER 移除 409 及移除后恢复；验收空间 14 最终仅有用户 43 为 OWNER，原 OWNER 42 为 ADMIN。SMTP 停止时邀请 8 的撤销通过独立事务真实提交，恢复后重试生成邀请 9 并收到邮件。 CI 首次发现 `SystemInfoApiIT` 的 schema 期望仍为 2003，已同步为 2004；失败日志中其余新增邀请场景均通过。

- [x] **Step 5: 文档、提交和推送**

提交 `feat(WS-003): 完成空间邀请与成员权限管理`，同步契约和进度，推送并检查 CI。

---

### Task 4（M2-15）: Redis 登出、全设备登出与密码重置

**需求：** FR-AUTH-005、FR-AUTH-007。

**Files:**
- Create: `identity/src/main/resources/db/migration/V1004__identity_password_reset.sql`
- Create: `identity/src/main/java/com/collabhub/identity/internal/security/AccessTokenBlacklist.java`
- Create: `identity/src/main/java/com/collabhub/identity/internal/security/RedisAccessTokenBlacklist.java`
- Create: `identity/src/main/java/com/collabhub/identity/internal/service/LogoutService.java`
- Create: `identity/src/main/java/com/collabhub/identity/internal/service/PasswordResetService.java`
- Modify: `JwtTokenIssuer`、`BearerTokenAuthenticationFilter`、`IdentityController`、环境配置、`identity/pom.xml`
- Test: `LogoutServiceTest`、`PasswordResetServiceTest`、`LogoutIT`、`PasswordResetIT`

**Interfaces:**
- Consumes: access token 的 `jti / exp / sid`、现有会话吊销、SMTP。
- Produces: `AccessTokenBlacklist.revoke(String jti, Instant expiresAt)`、`isRevoked(String jti)`；登出与重置接口。

- [x] **Step 1: 配置 Redis 并写失败测试**

Redis 7.4 在 WSL2 运行并绑定 `127.0.0.1:6379`，凭据只放环境变量。契约固定 `DELETE /api/v1/identity/sessions/current`、`DELETE /api/v1/identity/sessions`、`POST /api/v1/identity/password-reset/requests`、`POST /api/v1/identity/password-reset/confirm`。覆盖当前登出、全设备登出、旧 access 立即 401、refresh 立即 401、重置邮件一次性 30 分钟、重置后所有会话失效、未知邮箱响应一致。

- [x] **Step 2: 确认 RED**

Run: `./mvnw.cmd -pl identity -am test -Dtest=LogoutServiceTest,PasswordResetServiceTest -Dsurefire.failIfNoSpecifiedTests=false`

Expected: FAIL，黑名单和重置服务不存在。

- [x] **Step 3: 实现 Redis TTL 和重置令牌**

JWT 解析结果增加 `jti` 和 `expiresAt`。当前登出先把 jti 写入 Redis（TTL 为令牌剩余寿命），再吊销数据库会话；Redis 写失败时不执行登出，数据库失败时仅多保留一个安全黑名单项，重试仍可完成。全设备登出同时吊销全部数据库会话，其他 access token 因会话检查立即失效。过滤器在验签后检查黑名单。密码重置令牌只存哈希，30 分钟过期且一次性；重置密码、消费令牌、吊销全部会话在同一事务。

- [x] **Step 4: 自动化和真实 Redis 验收**

Run: `./mvnw.cmd test`

Expected: 全部通过。真实双会话请求验证当前登出只影响当前设备、全设备登出影响全部设备；旧 access 在 JWT 未过期时也立即 401；重置邮件链接第二次使用返回 410。查询 Redis key 的 TTL 不超过 access token 剩余时间。

实际：完整 mvn test 共 95 项通过，新增 LogoutIT 与 PasswordResetIT 覆盖 MySQL/Redis Testcontainers。最终打包成功；真实双会话验收中当前登出仅吊销当前设备，全设备登出使用户 62 的两条会话均为 LOGOUT_ALL；用户 63 重置后两条旧会话为 PASSWORD_RESET，旧密码 401、新密码 200、重放 410；Redis 黑名单实测 TTL=899 秒，V1004 和令牌消费状态已在 MySQL 核对。

- [x] **Step 5: 文档、提交和推送**

提交 `feat(AUTH-005): 完成登出与密码重置`，更新 Redis 环境、接口和排障文档，推送并检查 CI。

---

### Task 5（M2-16）: 文档创建、块结构与文档树

**需求：** FR-DOC-001、FR-DOC-002、FR-DOC-015、FR-WS-009。

**Files:**
- Create: `platform/src/main/java/com/collabhub/platform/document/DocumentAccess.java`
- Create: `platform/src/main/java/com/collabhub/platform/document/DocumentAccessPort.java`
- Create: `document/src/main/java/com/collabhub/document/internal/service/DocumentAccessAdapter.java`
- Create: `document/src/main/resources/db/migration/V3001__document_create_document_and_block.sql`
- Create: `document/src/main/java/com/collabhub/document/api/CreateDocumentRequest.java`
- Create: `document/src/main/java/com/collabhub/document/api/DocumentView.java`
- Create: `document/src/main/java/com/collabhub/document/api/BlockView.java`
- Create: `document/src/main/java/com/collabhub/document/api/MoveDocumentRequest.java`
- Create: `document/src/main/java/com/collabhub/document/internal/service/DocumentService.java`
- Create: `document/src/main/java/com/collabhub/document/web/DocumentController.java`
- Modify: `document/pom.xml`、`app/pom.xml`
- Test: `DocumentServiceTest`、`DocumentTreeServiceTest`、`CreateDocumentIT`、`DocumentTreeIT`

**Interfaces:**
- Consumes: 当前空间和 M2-12 的 `ProjectAccessPort`。
- Produces: 文档创建/详情、项目文档树和移动接口；块类型 `PARAGRAPH / HEADING / CODE / QUOTE / IMAGE`。`DocumentAccessPort.findAccess(workspaceId, documentId, userId)` 返回 `Optional<DocumentAccess>`；`DocumentAccess` 字段固定为 `workspaceId / documentId / readable / writable`，供 file 模块验证附件目标，不 import document 内部类型。

- [ ] **Step 1: 写文档与树失败测试**

契约固定 `POST /api/v1/documents`、`GET /api/v1/documents/{id}`、`GET /api/v1/documents/tree?projectId={id}`、`POST /api/v1/documents/{id}/move`。覆盖标题必填、创建后有初始 PARAGRAPH 块、块顺序稳定、最多 5 层、不能形成环、移动排序、WRITER 可编辑、READER 只读、跨项目/空间 404。

- [ ] **Step 2: 确认 RED**

Run: `./mvnw.cmd -pl document -am test -Dtest=DocumentServiceTest,DocumentTreeServiceTest -Dsurefire.failIfNoSpecifiedTests=false`

Expected: FAIL，文档领域模型不存在。

- [ ] **Step 3: 实现文档和块事务**

文档保存 `workspace_id / project_id / parent_id / title / sort_key / draft_revision / created_by` 和 UTC 时间；块保存 `document_id / block_id / type / content_json / position`。创建文档与初始块在一个事务；移动时锁定文档和父节点，拒绝超过 5 层及移动到自身后代。所有查询从 workspace_id 开始限定。

- [ ] **Step 4: 自动化和真实树验收**

Run: `./mvnw.cmd test`

Expected: 全部通过。真实请求创建 5 层树并拖拽排序，第 6 层返回 400；移动父节点到子节点返回 409；其他空间读取返回 404；MySQL 中初始块和排序键正确。

- [ ] **Step 5: 文档、提交和推送**

提交 `feat(DOC-001): 实现块文档与五级文档树`，推送并检查 CI。

---

### Task 6（M2-17）: 草稿自动保存与离线重放合并

**需求：** FR-DOC-003（M2 服务端部分）。

**Files:**
- Create: `document/src/main/resources/db/migration/V3002__document_draft_mutation.sql`
- Create: `document/src/main/java/com/collabhub/document/api/SaveDraftRequest.java`
- Create: `document/src/main/java/com/collabhub/document/api/DraftView.java`
- Create: `document/src/main/java/com/collabhub/document/internal/service/DraftService.java`
- Modify: `DocumentController`、文档 Repository
- Test: `DraftServiceTest`、`DraftMergeIT`

**Interfaces:**
- Consumes: M2-16 的块文档和 `draft_revision`。
- Produces: `PUT /api/v1/documents/{id}/draft`；请求包含 `baseRevision`、`clientMutationId` 和块变更集合。

- [ ] **Step 1: 写幂等与合并失败测试**

覆盖相同 `clientMutationId` 重放返回相同结果且不重复写、两个客户端修改不同块时双方内容保留、同一块基于旧 revision 修改返回 409、非法块类型 400、READER 不能保存。浏览器 localStorage 和两秒防抖在 M3 验证，本批用两次 HTTP 模拟离线后的重放。

- [ ] **Step 2: 确认 RED**

Run: `./mvnw.cmd -pl document -am test -Dtest=DraftServiceTest -Dsurefire.failIfNoSpecifiedTests=false`

Expected: FAIL，DraftService 不存在。

- [ ] **Step 3: 实现乐观锁和幂等记录**

`document_mutation` 唯一键为 `(document_id, client_mutation_id)`，保存请求哈希和响应 JSON。更新文档使用 `WHERE id=? AND draft_revision=?` 乐观锁；不同块变更可以合并，同一块旧版本写入返回 `409 DOCUMENT_VERSION_CONFLICT`。事务内保存变更和 mutation 响应，网络重试不产生第二份内容。

- [ ] **Step 4: 自动化和真实离线模拟验收**

Run: `./mvnw.cmd test`

Expected: 全部通过。客户端 A/B 读取相同 revision，分别修改不同块并依次提交，最终两块都存在；B 对同一块使用旧 revision 时返回 409；重复请求只增加一次 revision。

- [ ] **Step 5: 文档、提交和推送**

提交 `feat(DOC-003): 实现草稿幂等保存与离线合并`，推送并检查 CI。

---

### Task 7（M2-18）: 不可变发布版本与回滚

**需求：** FR-DOC-004、FR-DOC-006。

**Files:**
- Create: `document/src/main/resources/db/migration/V3003__document_revision.sql`
- Create: `document/src/main/java/com/collabhub/document/api/RevisionView.java`
- Create: `document/src/main/java/com/collabhub/document/api/RollbackRequest.java`
- Create: `document/src/main/java/com/collabhub/document/internal/service/RevisionService.java`
- Modify: `DocumentController`
- Test: `RevisionServiceTest`、`DocumentRevisionIT`

**Interfaces:**
- Consumes: 草稿块和 draft_revision。
- Produces: `POST /api/v1/documents/{id}/publish`、`GET /api/v1/documents/{id}/versions`、`POST /api/v1/documents/{id}/rollback`。

- [ ] **Step 1: 写不可变版本失败测试**

覆盖每次发布生成新 revision、快照 JSON 不随后续草稿改变、列表只保留最近 50 个、回滚生成新版本而不是覆盖旧版本、回滚后内容等于目标快照、READER 可读已发布版本但不能发布/回滚。

- [ ] **Step 2: 确认 RED**

Run: `./mvnw.cmd -pl document -am test -Dtest=RevisionServiceTest -Dsurefire.failIfNoSpecifiedTests=false`

Expected: FAIL，RevisionService 不存在。

- [ ] **Step 3: 实现快照和 50 条保留规则**

`document_revision` 保存文档 ID、单调递增 revision number、完整块快照、发布者、来源 revision 和 UTC 时间，旧记录只允许标记 `expired_at`，禁止 UPDATE 快照。发布与回滚使用文档行锁；回滚在一个事务内更新当前草稿并插入新 revision。第 51 个版本出现后只将最旧有效版本标记过期。

- [ ] **Step 4: 自动化和真实版本验收**

Run: `./mvnw.cmd test`

Expected: 全部通过。真实发布 51 次，分页/列表总数为 50；读取第 1 个版本快照验证未改变；回滚到目标版本后生成第 52 个版本，旧版本仍在历史或带明确过期标记。

- [ ] **Step 5: 文档、提交和推送**

提交 `feat(DOC-004): 实现不可变发布版本与回滚`，推送并检查 CI。

---

### Task 8（M2-19）: MinIO 小文件上传与附件挂载

**需求：** FR-FILE-001、FR-FILE-006 的 M2 文档附件部分、FR-WS-009。

**Files:**
- Create: `file/pom.xml` 及 `file` 模块源码
- Create: `file/src/main/resources/db/migration/V4001__file_create_file_and_attachment.sql`
- Create: `file/src/main/java/com/collabhub/file/internal/service/FileService.java`
- Create: `file/src/main/java/com/collabhub/file/internal/service/AttachmentService.java`
- Create: `file/src/main/java/com/collabhub/file/web/FileController.java`
- Create: `file/src/main/java/com/collabhub/file/web/AttachmentController.java`
- Modify: 根 `pom.xml`、`app/pom.xml`、`ModularityTest`、三个环境配置
- Test: `FileServiceTest`、`AttachmentServiceTest`、`FileUploadIT`

**Interfaces:**
- Consumes: 当前空间、M2-16 的 `DocumentAccessPort`、本机 MinIO S3 API。
- Produces: `POST /api/v1/files` multipart 上传、`POST /api/v1/attachments` 挂载、`GET /api/v1/attachments?targetType=DOCUMENT&targetId={id}` 查询。

- [ ] **Step 1: 启动本机 MinIO 并写失败测试**

MinIO 可执行文件与数据放 `D:\工具`，凭据只从环境变量读取。覆盖 10MB 边界成功、超过 10MB 返回 413、对象内容与上传一致、数据库只存对象键不存明文 Secret、文档附件挂载、删除文档不删除对象、跨空间挂载 404。`targetType` 预留 `DOCUMENT / COMMENT`；评论实体在 M3 创建后补评论挂载验收，本批不虚报评论联调通过。

- [ ] **Step 2: 确认 RED**

Run: `./mvnw.cmd -pl file -am test -Dtest=FileServiceTest,AttachmentServiceTest -Dsurefire.failIfNoSpecifiedTests=false`

Expected: FAIL，file 模块不存在。

- [ ] **Step 3: 实现对象存储和引用记录**

使用 MinIO 官方 S3 客户端；对象键为 `workspace/{workspaceId}/{UUID}`，数据库保存原始文件名、大小、SHA-256、MIME、对象键和创建者。上传与元数据失败时清理刚上传对象；附件记录文件、目标类型、目标 ID、空间和创建者。文档删除只改变文档软删除状态，不调用对象删除。

- [ ] **Step 4: 自动化和真实 MinIO 验收**

Run: `./mvnw.cmd test`

Expected: 全部通过。真实上传 1 字节和 10MB 文件，MinIO 下载后 SHA-256 一致；10MB+1 字节返回 413；挂载到文档后可查询；软删除文档后对象和附件记录仍存在；跨空间挂载返回 404。

- [ ] **Step 5: 文档、提交和推送**

提交 `feat(FILE-001): 实现小文件上传与文档附件`，更新 MinIO 环境，推送并检查 CI。

---

### Task 9（M2-20）: 审计基础与关键操作留痕

**需求：** FR-AUD-001、FR-AUD-002。

**Files:**
- Create: `audit/pom.xml` 及 `audit` 模块源码
- Create: `audit/src/main/resources/db/migration/V6001__audit_log.sql`
- Create: `platform/src/main/java/com/collabhub/platform/audit/AuditEvent.java`
- Create: `platform/src/main/java/com/collabhub/platform/audit/AuditPublisher.java`
- Create: `audit/src/main/java/com/collabhub/audit/internal/service/AuditService.java`
- Modify: 根 `pom.xml`、`app/pom.xml`、`ModularityTest`、注册/登录/邀请/角色/删除/发布/上传服务
- Test: `AuditServiceTest`、`AuditTrailIT`

**Interfaces:**
- Consumes: 已认证用户、请求 IP、User-Agent、空间、资源、操作结果。
- Produces: `AuditEvent` 和同步落库的审计记录；导出与分享功能实现时复用相同事件类型。

- [ ] **Step 1: 写字段完整性失败测试**

覆盖注册、登录成功/失败、邀请、角色变化、项目删除、文档发布、文件上传均产生记录；每条记录包含 actor、时间、IP、资源类型、资源 ID、action、result、workspace、User-Agent。密码、令牌、文件内容和请求体不得进入审计详情。

- [ ] **Step 2: 确认 RED**

Run: `./mvnw.cmd -pl audit -am test -Dtest=AuditServiceTest -Dsurefire.failIfNoSpecifiedTests=false`

Expected: FAIL，audit 模块不存在。

- [ ] **Step 3: 实现审计事件和独立记录**

审计表字段固定为 `actor_id / workspace_id / action / resource_type / resource_id / ip_address / user_agent / result / detail_json / occurred_at / created_at / updated_at`。成功事件在业务事务提交后记录；登录失败等安全事件使用独立事务，避免随主事务回滚。业务模块只发布平台事件，不 import audit 内部类型。

- [ ] **Step 4: 自动化和真实审计验收**

Run: `./mvnw.cmd test`

Expected: 全部通过。真实执行注册、失败登录、邀请、角色变更、项目删除、文档发布和上传，逐条查询 MySQL 验证字段完整；日志与审计详情中搜索不到密码和令牌。

- [ ] **Step 5: 文档、提交和推送**

提交 `feat(AUD-001): 实现关键操作审计留痕`，推送并检查 CI。

---

### Task 10（M2-21）: M2 双人全链路验收与里程碑收尾

**需求：** M2 出口条件及 FR-WS-009 全量越权复核。

**Files:**
- Create: `app/src/test/java/com/collabhub/M2AcceptanceIT.java`
- Create: `docs/api-m2-acceptance.md`
- Modify: `README.md`、`AGENTS.md`、`docs/requirements.md`、`docs/testing.md`、发现缺陷时对应模块文件
- Test: `M2AcceptanceIT` 和全部既有测试

**Interfaces:**
- Consumes: M2-12 至 M2-20 的全部公开 API。
- Produces: 可重复执行的 M2 验收用例和里程碑完成记录。

- [ ] **Step 1: 先写完整双人验收场景**

场景固定：A 注册并验证邮箱→登录→建空间→邀请 B；B 注册验证并接受→A 建项目并授权 B=WRITER→B 建文档、保存草稿、发布版本→B 上传并挂载附件→A 读取文档、树、版本和附件→B 登出后旧 token 401→逐项检查审计记录。另加跨空间读取/修改/移动/挂载全部 404 的参数化测试。

- [ ] **Step 2: 运行新验收并确认它能发现缺失行为**

Run: `./mvnw.cmd -pl app -am verify -Dit.test=M2AcceptanceIT -Dsurefire.failIfNoSpecifiedTests=false`

Expected: 若前九批存在未接通步骤，测试必须给出具体失败接口和断言；若前九批已全部接通，则首次执行直接通过，并保留完整响应与数据库断言作为证据。不得通过修改或删除断言制造失败。

- [ ] **Step 3: 修复验收暴露的问题并补齐文档**

每个缺陷先增加独立失败测试，再做最小修复。更新 M2 完成状态、API 清单、环境启动顺序、双人验收步骤和已知限制；评论附件、浏览器离线缓存和实时协同明确归入 M3，不将其写成已完成。

- [ ] **Step 4: 执行最终门禁**

Run: `./mvnw.cmd test` 和 CI `./mvnw.cmd verify`

Expected: 单元、架构、全部 Testcontainers 集成测试全绿。本机再以原生 MySQL、Redis、Mailpit、MinIO 跑通 Step 1 全链路；任何失败都保持 M2 未完成。

- [ ] **Step 5: 提交并发布 M2 收尾状态**

提交 `test(M2): 完成双人协作全链路验收`，推送并核对远程 hash、CI 状态和工作区。里程碑复盘记录做了什么、测试数量变化和下一版需要改进的事项。

---

## 覆盖矩阵

| 剩余需求 | 对应批次 |
|---|---|
| FR-PRJ-001 / FR-PRJ-002 | M2-12 |
| FR-AUTH-002 | M2-13 |
| FR-WS-003 / FR-WS-004 / FR-WS-005 | M2-14 |
| FR-AUTH-005 / FR-AUTH-007 | M2-15 |
| FR-DOC-001 / FR-DOC-002 / FR-DOC-015 | M2-16 |
| FR-DOC-003 | M2-17 |
| FR-DOC-004 / FR-DOC-006 | M2-18 |
| FR-FILE-001 / FR-FILE-006 | M2-19，评论挂载在 M3 评论实体出现后补验 |
| FR-AUD-001 / FR-AUD-002 | M2-20，导出/分享事件在对应 P1 功能出现时接入 |
| FR-WS-009 / M2 出口 | 每批越权测试 + M2-21 总验收 |

## 完成定义

只有 10 个批次的代码、测试、真实验收、文档、提交和 CI 全部完成，才把项目状态标为“M2 完成”。批次内任何测试失败都不能顺延到下一批；环境缺失也必须在当前批次解决并验证。
