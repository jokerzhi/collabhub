# CollabHub

一个支持多人实时协作的文档与知识空间。个人项目，目标是把一整套 Java 服务端技术栈落到真实业务里，而不是做一个 CRUD 演示。

> 需求见 [docs/requirements.md](docs/requirements.md)，环境见 [docs/environment.md](docs/environment.md)，
> 架构决策见 [docs/adr](docs/adr/)，测试见 [docs/testing.md](docs/testing.md)，排障见 [docs/troubleshooting.md](docs/troubleshooting.md)。

## 当前进度

**M1 地基已完成，M2 MVP 开发中。**

- ✅ M2-1：用户、凭证、会话表迁移（V1001）
- ✅ M2-2：邮箱注册，Argon2id 密码哈希
- ✅ M2-3：登录、JWT 双令牌、连续失败锁定
- ✅ M2-4：Spring Security 认证过滤器、当前用户接口
- ✅ M2-5：创建工作空间，唯一 slug，创建者自动成为 OWNER（V2001）
- ✅ M2-6：空间列表与切换，使用 `X-Workspace-Id` 建立经成员校验的当前空间上下文
- ✅ M2-7：refresh token 一次性轮换；重放旧令牌时吊销该用户全部会话（V1002）
- ✅ M2-8：修改密码；校验旧密码，保留当前会话并立即吊销其他会话的 access/refresh token
- ✅ M2-9：创建项目（V2002）；名称、描述、图标和颜色；空间隔离与角色校验
- ✅ M2-10：项目分页列表；统一分页格式、稳定排序、空页和 GUEST 数据隔离
- ✅ M2-11：项目详情；当前空间查询、软删除过滤、跨项目空间和 GUEST 访问隐藏
- ✅ M2-12：项目修改/删除/恢复与项目成员；READER/WRITER/MANAGER 和 GUEST 项目授权（V2003）
- ✅ M2-13：SMTP 与邮箱验证；注册邮件、24 小时一次性哈希令牌、确认与防枚举重发（V1003）
- ✅ M2-14：空间邀请与成员管理（`V2004`；7 天一次性邮件邀请、成员角色/移除、所有权转让与唯一 OWNER）
- ✅ M2-15：Redis 登出、全设备登出与密码重置（`V1004`；jti 黑名单 TTL、双令牌即时失效、30 分钟一次性重置邮件）
- ⏳ 下一批：M2-16 / FR-DOC-001、FR-DOC-002、FR-DOC-015 文档创建、块结构与文档树
- 前端 Vue 3 从 M3 开始；M2 只交付 API
- M2 剩余功能已拆为 [10 个可独立验收的开发批次](docs/superpowers/plans/2026-12-21-m2-completion-in-10-batches.md)（M2-12 至 M2-21）

## 技术栈

| 领域 | 选型 | 说明 |
|---|---|---|
| 语言 | JDK 25 LTS | 虚拟线程承载 IO 密集型请求 |
| 框架 | Spring Boot 3.5 | 生态成熟 |
| 架构 | 模块化单体 + Spring Modulith + ArchUnit | 一个部署单元，模块边界可执行 |
| 主库 | MySQL 8.0 | 当前使用本机 Windows 服务 |
| 持久层 | MyBatis-Plus | 见 ADR-0005 |
| 迁移 | Flyway | 所有表结构变更可追溯 |
| 认证 | Spring Security + JJWT + Argon2id | 无状态 Bearer access token |
| 吊销 | Redis | access token jti 黑名单；TTL 不超过令牌剩余寿命 |
| 邮件 | Spring SMTP + 本机 Mailpit | 验证邮件；本地 Web 查看端口 8025 |
| 错误 | RFC 9457 ProblemDetail | 见 ADR-0004 |
| 前端 | Vue 3 + TypeScript + Vite | M3 开始 |
| 测试 | JUnit 5 + Testcontainers + ArchUnit | 集成测试连真实 MySQL/Redis，架构规则可断言 |
| 后续按需 | RabbitMQ、MinIO、OpenSearch、Qdrant | 等业务阶段需要时再引入 |

## 目录结构

```text
collabhub/
├── platform/     技术底座：错误模型、CurrentUser、请求上下文、可观测性
├── identity/     注册登录、JWT、认证过滤器、会话
├── workspace/    工作空间、成员、角色、项目
├── document/     文档、评论、实时协同
├── app/          唯一部署单元：启动类、环境配置、集成测试
├── infra/        建库脚本和后续中间件配置
└── docs/         需求、环境、ADR、测试和排障文档
```

依赖方向是 `app → 业务模块 → platform`。业务模块之间不直接依赖，跨模块能力通过公开接口或 platform 的共享上下文完成。

## 快速开始

### 1. 准备环境

- JDK 25
- MySQL 8，已创建 `collabhub` 数据库和应用账号
- Mailpit（本地 SMTP 与邮件查看），安装和启动命令见环境基线
- Maven 无需单独安装，使用仓库自带的 `mvnw`

本机已安装到 `D:\工具`，MySQL 服务名为 `CollabHubMySQL8`。详细路径和配置见 [环境基线](docs/environment.md)。

### 2. 运行无 Docker 测试

```powershell
.\mvnw.cmd test
```

该命令执行单元测试、Spring Modulith 模块边界和 ArchUnit 架构规则。`verify` 还会执行 Testcontainers 集成测试，需要 Docker；当前本地开发不依赖 Docker，集成测试由 GitHub CI 执行。

### 3. 打包并启动

```powershell
.\mvnw.cmd package -DskipTests
java -jar app\target\app-0.1.0-SNAPSHOT-exec.jar
```

多模块首次运行时先完成完整 `package`，让各模块参与同一个 Reactor 构建。不要只构建 `app` 而缺少兄弟模块。

### 4. 验证

```powershell
curl http://localhost:8080/actuator/health
curl http://localhost:8080/api/v1/system/info
```

系统信息中的 `javaVersion` 应以 `25` 开头，`database` 为 `8.0.x`，当前 `schemaVersion` 为 `2004`。响应包含 `traceId` 说明链路追踪在工作。

### 5. 在 IDEA 中运行

打开项目根目录，等待 Maven 导入完成，然后运行仓库自带的 [`.run/CollabHub.run.xml`](.run/CollabHub.run.xml)。

- Project SDK 选择已注册的 Temurin JDK 25
- IDEA 使用其兼容的 Maven 导入机制；命令行使用 Maven Wrapper
- 如果 8080 已被 JAR 实例占用，先停止该实例再运行 IDEA 配置

## 配置环境

| 环境 | 文件 | 说明 |
|---|---|---|
| 开发 | `application-dev.yml` | 默认环境，保留开发 SQL 和 DEBUG 日志 |
| 测试 | `application-test.yml` | 集成测试显式激活 `test`，降低追踪采样 |
| 生产 | `application-prod.yml` | 强制外部传入数据库、JWT 和 CORS 配置 |

通过 `SPRING_PROFILES_ACTIVE` 切换环境。生产必须显式设置为 `prod`，并提供 `DB_URL`、`DB_USER`、`DB_PASSWORD`、`JWT_SECRET`、`APP_CORS_ALLOWED_ORIGINS`、`MAIL_HOST`、`MAIL_PORT`、`MAIL_USERNAME`、`MAIL_PASSWORD`、`MAIL_FROM`、`MAIL_VERIFICATION_URL`、`MAIL_INVITATION_URL`、`MAIL_PASSWORD_RESET_URL`，以及 `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`。真实密钥不得提交到 Git。

## 已实现 API

| 方法 | URL | 认证 | 说明 |
|---|---|---|---|
| POST | `/api/v1/identity/users` | 公开 | 注册，201 |
| POST | `/api/v1/identity/sessions` | 公开 | 登录，200 + 双令牌 |
| POST | `/api/v1/identity/sessions/refresh` | refresh token | 一次性轮换双令牌；旧令牌重放时吊销全部会话 |
| GET | `/api/v1/identity/users/me` | Bearer | 当前用户，200 |
| POST | `/api/v1/identity/users/me/password` | Bearer | 修改密码，204；保留当前会话，吊销其他会话双令牌 |
| DELETE | `/api/v1/identity/sessions/current` | Bearer | 当前设备登出，jti 写入 Redis 黑名单并吊销当前会话 |
| DELETE | `/api/v1/identity/sessions` | Bearer | 全设备登出，所有 access/refresh token 立即失效 |
| POST | `/api/v1/identity/password-reset/requests` | 公开 | 请求重置邮件，统一 202，防止账号枚举 |
| POST | `/api/v1/identity/password-reset/confirm` | 公开 + 重置令牌 | 30 分钟一次性重置；成功 204 并吊销全部会话 |
| POST | `/api/v1/identity/email-verification/confirm` | 公开 + 验证令牌 | 确认邮箱，200；无效/过期/重放 410 |
| POST | `/api/v1/identity/email-verification/resend` | 公开 | 重发验证邮件，202；不泄露账号是否存在 |
| POST | `/api/v1/workspaces` | Bearer | 创建工作空间，201，创建者为 OWNER |
| GET | `/api/v1/workspaces` | Bearer | 返回当前用户加入的空间数组 |
| GET | `/api/v1/workspaces/current` | Bearer + `X-Workspace-Id` | 返回当前选择的空间；缺少请求头 400，非成员 404 |
| POST | `/api/v1/workspaces/invitations` | Bearer + `X-Workspace-Id` | 已验证 OWNER/ADMIN 邀请；新邀请 201，有效重复邀请 200 且不重发 |
| POST | `/api/v1/workspaces/invitations/accept` | Bearer + 邀请令牌 | 验证邮箱绑定后接受；成功 200，无效/过期/重放 410 |
| PATCH/DELETE | `/api/v1/workspaces/members/{userId}` | Bearer + `X-Workspace-Id` | OWNER/ADMIN 改角色或软移除；OWNER 只能转让 |
| POST | `/api/v1/workspaces/ownership` | Bearer + `X-Workspace-Id` | OWNER 转让所有权；原 OWNER 降为 ADMIN |
| POST | `/api/v1/projects` | Bearer + `X-Workspace-Id` | 在当前空间创建项目，201；GUEST 403，非成员 404 |
| GET | `/api/v1/projects` | Bearer + `X-Workspace-Id` | 项目分页列表，统一 `page/size/total/records`；GUEST 仅授权项目 |
| GET | `/api/v1/projects/{projectId}` | Bearer + `X-Workspace-Id` | 项目详情；跨项目空间、软删除和未授权 GUEST 返回 404 |
| PATCH | `/api/v1/projects/{projectId}` | Bearer + `X-Workspace-Id` | 修改项目资料；OWNER/ADMIN/MANAGER |
| DELETE | `/api/v1/projects/{projectId}` | Bearer + `X-Workspace-Id` | 软删除项目，204 |
| POST | `/api/v1/projects/{projectId}/restore` | Bearer + `X-Workspace-Id` | 恢复已删除项目，200 |
| GET/PUT/DELETE | `/api/v1/projects/{projectId}/members[/{userId}]` | Bearer + `X-Workspace-Id` | 项目成员列表、角色分配和移除 |
| GET | `/api/v1/system/info` | 公开 | 应用、Java、数据库和迁移版本 |
| GET | `/actuator/health` | 公开 | 健康检查 |

修改密码需要提交 `currentPassword` 和 `newPassword`。access token 通过 `sid` 声明绑定数据库会话，认证时逐请求检查会话状态，因此其他会话被吊销后，其 access token 不需要等待 JWT 自然过期。完整字段、错误码和验收路径见 [修改密码接口契约](docs/api-change-password.md)。

注册事务提交后发送验证邮件。令牌采用 256 位随机数，数据库只存 SHA-256 哈希，24 小时后过期且只能使用一次；重发使旧令牌失效，未知邮箱与已验证邮箱返回相同的 202。SMTP 失败保留账号和 FAILED 重试记录。完整契约见 [邮箱验证接口](docs/api-email-verification.md)。

创建项目需要提交 `name`，可选 `description`、`icon`、`color`。`workspaceId` 和 `createdBy` 由服务端从已验证的空间及认证上下文生成；OWNER、ADMIN、MEMBER 可创建，GUEST 返回 403。完整字段、默认值、错误码和验收路径见 [创建项目接口契约](docs/api-create-project.md)。

项目列表默认 `page=1&size=20`，`size` 最大 100，固定按 `createdAt DESC、id DESC` 排序；超出末页返回空数组。OWNER、ADMIN、MEMBER 可读取当前空间未删除项目，GUEST 只读取被明确授权的未删除项目。完整契约见 [项目分页列表接口](docs/api-list-projects.md)。

项目详情查询同时限定项目 ID、空间 ID 和软删除状态。不存在、属于其他空间或 GUEST 未获项目授权时统一返回 `404 PROJECT_NOT_FOUND`；非法项目 ID 返回 `400 INVALID_PROJECT_ID`。完整契约见 [项目详情接口](docs/api-get-project.md)。

项目资料修改、软删除、恢复和成员管理仅 OWNER、ADMIN、MANAGER 可执行；WRITER 面向文档内容写入，不能管理项目。项目成员必须来自当前空间有效成员，角色为 READER、WRITER、MANAGER。完整契约见 [项目写操作与成员接口](docs/api-project-write-and-members.md)。

登出与密码重置契约见 [登出与密码重置接口](docs/api-logout-password-reset.md)。当前登出先写 Redis 黑名单再吊销会话；密码重置在同一事务中消费令牌、更新密码并吊销全部会话。

空间邀请使用 7 天一次性哈希令牌，可邀请尚未注册的邮箱；接受者必须完成该邮箱验证。成员写入通过空间行锁串行化，转让后原 OWNER 变为 ADMIN。完整契约见 [空间邀请与成员管理接口](docs/api-workspace-invitations.md)。

空间切换采用无状态方式：客户端保存用户选择的空间 ID，后续空间相关请求携带 `X-Workspace-Id`。服务端逐请求校验有效成员关系并建立 `WorkspaceContext`，请求结束后清理；不根据客户端提交的角色或空间名称授权。

错误统一使用 `application/problem+json`，包含稳定 `code`、用户可读 `detail` 和排障用 `traceId`。分页、接口契约和小步交付规则见 [AGENTS.md](AGENTS.md)。

## 常用命令

| 命令 | 作用 |
|---|---|
| `.\mvnw.cmd test` | 无 Docker 单元与架构测试 |
| `.\mvnw.cmd verify` | 全量构建与 Testcontainers 集成测试 |
| `.\mvnw.cmd package -DskipTests` | 打包可执行 JAR |
| `java -jar app\target\app-0.1.0-SNAPSHOT-exec.jar` | 启动应用 |
| `Get-Service CollabHubMySQL8` | 查看本机 MySQL 服务 |

## 约定

- **模块边界**：跨模块调用走公开接口，禁止访问其他模块的 `internal` 包。
- **数据库迁移**：每个模块自带 `db/migration`，版本按号段分配；已执行脚本永不修改。
- **接口契约**：先明确 URL、参数、响应、状态码、错误码，再开发前后端。
- **错误响应**：统一 RFC 9457，不自造 `Result<T>` 或错误信封。
- **分页**：统一 `page / size / total / records`。
- **提交与同步**：提交信息引用需求编号；每次修改完成后同步文档、验证、提交并推送。
