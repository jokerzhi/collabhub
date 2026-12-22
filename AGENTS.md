# AGENTS.md

给 AI 编码助手（Claude Code / Copilot / Cursor / DSH 等）的项目约定。
**动代码之前先读这一页**，比读整个仓库快。

---

## 这个项目是什么

一个模块化单体的协作文档平台。业务目标在 `docs/requirements.md`，
每条需求都有编号（`FR-DOC-004` 这种），代码和提交信息都要引用编号。

当前进度：**M1 地基完成；M2 进行中**。

- ✅ M2-1：`identity` 的 `V1001` 迁移（`user_account` / `user_credential` / `user_session`）
- ✅ M2-2：注册接口 `POST /api/v1/identity/users`（Argon2id + 邮箱唯一）
- ✅ M2-3：登录 `POST /api/v1/identity/sessions`（JWT 双令牌 + 失败锁定）
- ✅ M2-4：受保护接口 + 认证过滤器（Spring Security；`GET /api/v1/identity/users/me` 用 accessToken 识别用户）
- ✅ M2-5：创建工作空间（`V2001`；`POST /api/v1/workspaces`；唯一 slug + 创建者自动成为 OWNER）
- ✅ M2-6：空间列表与切换（`GET /api/v1/workspaces`、`GET /api/v1/workspaces/current`；`X-Workspace-Id` + 成员校验 + 跨空间 404）
- ✅ M2-7：refresh token 一次性轮换与重放全量吊销（`V1002`；`POST /api/v1/identity/sessions/refresh`）
- ✅ M2-8：修改密码（`POST /api/v1/identity/users/me/password`；校验旧密码；access token 绑定会话；保留当前会话并立即吊销其他会话双令牌）
- ✅ M2-9：创建项目（`V2002`；`POST /api/v1/projects`；空间上下文 + OWNER/ADMIN/MEMBER 可写 + GUEST 403 + 跨空间 404）
- ✅ M2-10：项目分页列表（`GET /api/v1/projects`；统一 `page/size/total/records`；稳定排序 + 空页 + GUEST 授权过滤）
- ✅ M2-11：项目详情（`GET /api/v1/projects/{projectId}`；当前空间 + 软删除过滤 + 跨项目空间/GUEST 404）
- ✅ M2-12：项目 CRUD 与项目成员（`V2003`；项目修改/删除/恢复；READER/WRITER/MANAGER；GUEST 仅授权项目）
- ✅ M2-13：SMTP 与邮箱验证（`V1003`；注册邮件、24 小时一次性哈希令牌、确认与重发；`IdentityPort` 供邀请识别 ACTIVE 用户）
- `document` 仍只有包声明，没有业务代码
- ✅ M2-14：空间邀请与成员管理（`V2004`；7 天一次性哈希令牌、已验证邀请者、成员改角色/移除、所有权转让后原 OWNER 降为 ADMIN）
- ✅ M2-15：Redis 登出、全设备登出与密码重置（`V1004`；jti 黑名单 TTL、30 分钟一次性哈希令牌、重置后全部会话失效）
- M2 收尾按 [10 批次实施计划](docs/superpowers/plans/2026-12-21-m2-completion-in-10-batches.md) 执行，下一批为 M2-16 / FR-DOC-001

---

## 动手之前，按顺序读

1. `docs/requirements.md` 第 2、3、8 节 —— 做什么、不做什么、里程碑
2. `docs/adr/` —— 已经定下来的架构决策，**不要推翻，除非写新 ADR**
3. 本文件 —— 编码约定

---

## 常用命令

```powershell
.\mvnw.cmd test                                # 无 Docker：单元测试 + 架构测试
.\mvnw.cmd verify                              # CI：额外执行 Testcontainers 集成测试
.\mvnw.cmd package -DskipTests                 # 完整 Reactor 打包
java -jar app\target\app-0.1.0-SNAPSHOT-exec.jar  # 本地启动
Get-Service CollabHubMySQL8                    # 查看本机 MySQL 服务
```

改完任何代码，**至少跑一次 `.\mvnw.cmd test`**。边界测试挂在里面。

---

## 代码结构

```
com.collabhub
├── platform/          技术底座，OPEN 模块，任何模块都可以依赖它
├── identity/          身份与账号
├── workspace/         工作空间与项目
├── document/          文档、评论、协同
└── CollabHubApplication   唯一启动类（在根包）
```

每个业务模块内部：

```
<module>/
├── <Module>Api.java   跨模块调用的唯一入口
├── api/               对外 DTO（record）
├── internal/          实现细节，禁止跨模块访问
│   ├── domain/
│   ├── repository/
│   └── service/
└── web/               本模块 Controller
```

### 三条硬规则

1. **业务模块之间不许互相 import**。需要别人的数据，调它的 `*Api` 接口。
2. **platform 不许依赖任何业务模块**。
3. **Controller 不许直接碰 `JdbcTemplate` / Repository**，必须经过 Service。

三条都会被拦住，但**把关的角色不同**（详见 [docs/testing.md](docs/testing.md) §2）：

- 规则 1 由 **Maven 依赖**兜底（pom 没声明就编译不过），Modulith 复核
- 规则 2 由 Maven + ArchUnit 双重
- 规则 3 **只有 ArchUnit 能管**，编译器不会拦你——所以写 Controller 时格外注意

越界了 `mvnw test` 会直接失败，不用等人 review。

---

## 编码约定

| 项 | 约定 |
|---|---|
| 语言级别 | Java 25。优先用 `record`、`sealed`、`switch` 模式匹配 |
| Lombok | **不用**。record + 显式构造器就够了，Lombok 会破坏调试体验 |
| 依赖注入 | 构造器注入，字段一律 `private final`。不用 `@Autowired` 注解字段 |
| 可变状态 | 默认不可变。要改的对象用 `with*` 方法返回新实例 |
| 空值 | 方法参数用 `Objects.requireNonNull` 或 `@NonNull`，返回值尽量不返回 null |
| 时间 | 数据库存 UTC，展示层按用户时区转换。用 `Instant` / `OffsetDateTime`，不用 `Date` |
| 事务 | `@Transactional` 只加在 Service 的公开方法上，不加在 Controller |
| 日志 | `private static final Logger log = LoggerFactory.getLogger(X.class);`，参数化 `log.info("id={}", id)` |
| 异常 | 业务失败抛 `BusinessException(status, code, message)`；程序错误直接抛，交给全局处理器 |
| 注释 | 中文，**详细到只看注释就能看懂**。见下方「注释标准」 |
| 创建日期 | 每个新建顶层 class / interface / record / enum 的类级 JavaDoc 必须包含 `@date yyyy-MM-dd HH:mm`，使用本地时间并精确到分钟。已有类型优先从 Git 首次提交确认；无法确认就不猜、不添加 |

---

## 接口、分页与环境约定

### 接口契约先行

写前后端代码之前，先根据需求编号确定接口契约。至少写清：

- HTTP 方法、完整 URL、路径参数、查询参数和请求体字段
- 字段类型、是否必填、长度/取值范围、是否可为 `null`
- 成功状态码、响应字段、认证要求、所属 `workspace_id` 上下文
- 每种预期失败对应的 HTTP 状态码和稳定错误码

契约写在需求说明、接口设计记录或 `.http` 验收文件中。前后端都按同一份契约开发；
需要改字段或语义时先改契约并评估调用方影响，不能只改一端。

### 响应与异常

- 成功响应直接返回 DTO / record，**不增加 `Result<T>` 或 `{code, message, data}` 信封**
- 错误统一使用 ADR-0004 的 RFC 9457 `application/problem+json`
- `status` 与 HTTP 状态码一致；`title` / `code` 是稳定机器标识；`detail` 是面向用户的中文说明
- 字段校验错误放 `errors`；排障标识放 `traceId`；不要暴露堆栈、SQL、密钥或账号是否存在
- 业务失败抛 `BusinessException(status, code, message)`；Controller、过滤器和认证入口都复用全局异常处理器

### 分页

所有分页列表统一返回以下结构，不再按模块发明 `list`、`rows`、`current` 等同义字段：

```json
{
  "page": 1,
  "size": 20,
  "total": 135,
  "records": []
}
```

- `page` 从 **1** 开始，默认 `1`；`size` 默认 `20`，最大 `100`
- `total` 是符合条件的总记录数；`records` 是当前页数据，没有数据时返回 `[]`，不返回 `null`
- 查询必须有稳定排序，并尽可能用唯一 `id` 作为最后排序条件，避免翻页时重复或漏数据
- 非法分页参数返回 `400 VALIDATION_FAILED`；超出末页时正常返回空 `records`
- 第一个分页接口已在 M2-10 启用 MyBatis-Plus `PaginationInnerInterceptor`；统一使用 `PageQuery` / `PageResponse`，并补总数、空页和边界测试

### 配置环境与密钥

| 环境 | 配置 | 用途 |
|---|---|---|
| 公共 | `application.yml` | 所有环境一致的配置；默认激活 `dev` |
| 开发 | `application-dev.yml` | 本机 MySQL、开发日志、开发 CORS |
| 测试 | `application-test.yml` | 自动化测试；集成测试通过 `@SpringBootTest(properties = "spring.profiles.active=test")` 显式激活 |
| 生产 | `application-prod.yml` | 关闭开发日志和详细健康信息，收紧外部配置 |

- 用 `SPRING_PROFILES_ACTIVE` 切换环境；生产启动必须显式设为 `prod`
- 生产数据库地址、账号、口令、JWT 密钥和生产 CORS 必须来自环境变量，不提供源码默认值
- 仓库中只允许保留**明确标注的本地开发默认值**；真实口令和密钥放环境变量或本地 `.env`，不得提交
- 修改共享配置时检查三个环境，避免只修 `dev` 导致测试或生产行为漂移

---

## 注释标准

**目标：读者只看注释就能理解这段代码在做什么、为什么这么做。**
这不是"多写点"，而是"写在对的地方"。

### 各类代码必须说明什么

| 位置 | 必须写清 |
|---|---|
| 类 / record | 它负责什么、在架构里的位置（属于哪个模块、被谁调用）、**明确不负责什么** |
| 公开方法 | 每个参数的含义与约束、返回值、会抛什么异常、有没有副作用（写库/发消息/调外部服务） |
| 复杂逻辑 | 为什么这么算、为什么选这个算法、改动它会影响什么 |
| SQL 迁移 | 每张表存什么、关键字段含义、约束为什么存在、为什么不那么设计 |
| 魔法数字 | 这个 `16 * 1024`、`0.7`、`7877` 是哪来的、取值依据 |
| 临时方案 | 为什么先这样、什么时候该改、改的时候注意什么 |

### 五条要求

1. **解释「为什么」，不解释「是什么」**。代码已经写了是什么，注释重复一遍等于没写。
2. **写边界和坑**。「这里必须用 X，因为 Y」比「这里用了 X」值钱一百倍。
3. **写不做什么**。类注释里写清「本类不处理 XX」，能挡住以后被人塞进不该有的逻辑。
4. **与代码同步**。发现注释和代码不一致，立刻改注释；留着错的注释比没有更糟。
5. **不写废话**。禁止 `// 设置 name`、`// 循环遍历`、`// 返回结果` 这类同义反复。

### 好坏对照

```java
// ❌ 重复代码，信息量为零
// 查询用户
User user = repository.findByEmail(email);

// ✅ 解释「为什么必须这么写」
// 邮箱在注册时统一转小写入库，查询前也要转，
// 否则 "Alice@X.com" 查不到 "alice@x.com"
User user = repository.findByEmail(email.toLowerCase(Locale.ROOT));
```

```java
// ❌ 只说了用了什么，没说为什么这么用
// 用 argon2 加密
String hash = encoder.encode(raw);

// ✅ 写清参数取舍，改参数的人知道后果
// m=16MB / t=2：单次约 50ms，用户登录无感；
// 但攻击者每开一个并发就要吃 16MB 内存，GPU 暴力破解成本因此高一个量级。
// 调低会让离线爆破变便宜，调高会拖慢登录。
String hash = new Argon2PasswordEncoder(16, 32, 1, 16 * 1024, 2).encode(raw);
```

### 类注释模板

```java
/**
 * 一句话：这个类做什么。
 *
 * <p>在架构中：属于 identity 模块，被 IdentityController 调用，
 * 只依赖 platform 的错误模型和本模块的 Repository。
 *
 * <p>关键设计：
 * <ul>
 *   <li>为什么这么实现</li>
 *   <li>有什么权衡 / 代价</li>
 *   <li>有哪些已知坑</li>
 * </ul>
 *
 * <p>不负责：认证、授权、审计 —— 那些分别由 Xxx、Yyy 负责。
 */
```

---

## 交付节奏

每个功能按以下顺序小步完成，每一步通过后保存可检查的结果：

1. 明确需求编号和接口契约
2. 先写会失败的边界测试 / 接口测试，确认失败原因正确
3. 完成当前步骤所需的 Flyway 迁移、实体、Repository、Service 和接口实现
4. 跑测试并检查架构边界；有前端任务时再实现页面和 API 调用
5. 用真实 HTTP 请求或页面操作完成前后端联调，再汇报证据

不要一次性生成整个模块。迁移、后端接口、前端页面可以分别提交，出现问题时能精确回滚。

**每个完整批次的全部功能、测试和真实验收完成后，必须同步更新相关文档，再一次性提交并推送到 `main`。**
所有代码提交都直接在 `main` 分支完成；中间小功能不单独提交，不创建功能分支或 worktree，不做分支合并；文档更新包含在批次提交中，推送后核对远程提交和完整 CI。

每完成一条需求，按这个顺序收尾，**缺一步都不算完成**：

1. **本地全量测试**
   ```powershell
   .\mvnw.cmd verify
   ```
   必须全绿（单元 + 集成）。红了不许提交。

2. **提交**
   ```powershell
   git add -A
   git commit -m "feat(AUTH-003): 登录接口，JWT 双令牌 + 失败锁定"
   ```

3. **推送**
   ```powershell
   git push
   ```

4. **汇报带证据**
   - commit hash
   - 测试结果（多少用例、是否全绿）
   - 关键验证（真实请求的返回、库里的数据）

### 一次提交 = 一个完整验收批次

同一批次的接口、配置、测试和文档作为一个可验证整体提交；不同需求编号或未验收改动不得混入。

### 提交前自查

- [ ] `.\mvnw.cmd verify` 全绿
- [ ] `git status` 里没有 `.env`、密钥、日志文件
- [ ] 提交信息符合 `<type>(<需求编号>): 说明`
- [ ] 新代码的注释解释的是「为什么」，不是「是什么」

---

## 数据库

- 迁移脚本放各自模块的 `src/main/resources/db/migration/`
- 版本号按号段：platform `1-999`、identity `1001-1999`、workspace `2001-2999`、document `3001-3999`
- **已执行过的迁移脚本永远不要改**，要改表就新增一个脚本
- 所有表必须有：`id`（BIGINT 自增或 UUID）、`created_at`、`updated_at`
- 业务表必须有 `workspace_id`（多租户隔离的根）
- 字符集 `utf8mb4`，排序规则 `utf8mb4_0900_ai_ci`（要存 emoji）
- 外键：项目里**不建物理外键**，靠应用层保证 + 定期一致性检查（原因：分库和归档时外键会挡路，写在 ADR 里）

### 持久层（MyBatis-Plus，见 [ADR-0005](docs/adr/0005-switch-to-mybatis-plus.md)）

分层是 `Service → Repository → Mapper → DB`，**Service 里不出现任何 MyBatis 类型**。
Repository 是薄适配层，负责「领域语义 ↔ 实体/SQL」的转换。

| 规则 | 说明 |
|---|---|
| 实体用可变 POJO | `internal/entity/*Entity`，映射表结构，MyBatis-Plus 需要无参构造 + setter。不加 Lombok，getter/setter 手写 |
| DTO / 查询结果用 record | 对外返回、以及 `AuthRow` 这类联表查询结果，保持不可变 |
| `updateById` 只更新非 null 字段 | 想把某列改回 **NULL**（比如解除 `locked_until`），必须写显式 SQL 或用 `UpdateWrapper.set` |
| 软删除要自己写 | 没启用 MP 的逻辑删除插件，每条查询都要带 `deleted_at IS NULL` |
| 时间仍是 UTC | 实体字段是 `LocalDateTime`，Repository 负责 `Instant` ↔ UTC `LocalDateTime` 转换 |
| 看 SQL | 开发期已开 `log-impl`，SQL 会打到日志。Wrapper 出问题时这是唯一线索 |

`@Mapper` 注解即可，不需要 `@MapperScan` —— 每个模块自己声明自己的 Mapper，不会互相串。

---

## 测试

| 类型 | 命名 | 跑在哪 | 要求 |
|---|---|---|---|
| 单元测试 | `*Test` | surefire，`mvn test` | 不连数据库，毫秒级 |
| 集成测试 | `*IT` | failsafe，`mvn verify` | 用 Testcontainers，连真实 MySQL |

新增一个接口，至少要有一条集成测试断言「状态码 + 关键字段」。
新增一个业务规则，至少要有一条单元测试覆盖边界条件。

测试方法名用英文，避免不同平台编码问题。

**写测试之前先读 [docs/testing.md](docs/testing.md)**：里面有三层测试的分工、每条架构规则防的是什么、
失败信息怎么读，以及"新增接口 / 新增业务规则 / 新增架构约束"三套模板，直接抄。

---

## 提交信息

```
<type>(<需求编号>): <一句话说明>

feat(DOC-004): 文档每次发布生成不可变版本
fix(AUTH-003): 登录失败锁定时间未生效
refactor(WS-001): 抽取租户上下文解析
docs(ADR): 新增持久层选型决策
test(FILE-003): 补秒传的哈希冲突用例
```

`type` 只用 `feat / fix / refactor / docs / test / chore`。

---

## 不要做的事

- ❌ 不要在 `app` 模块里写业务代码（它只负责装配和配置）
- ❌ 不要为了图快把两个模块的表放进同一个 Service
- ❌ 不要引入新的重量级依赖而不写 ADR
- ❌ 不要在 Controller 里拼错误响应（统一用 `BusinessException`）
- ❌ 不要用 `System.out.println`，也不要吞异常
- ❌ 不要把真实密码、密钥写进代码或配置文件，用环境变量（`.env` 已在 `.gitignore`）
- ❌ 不要直接修改已执行的 Flyway 迁移、已接受 ADR 或历史需求语义；分别新增迁移、新 ADR、新需求条目
- ❌ 不要手工修改 `target/`、`.idea/` 等生成内容，也不要把本地 `.env`、日志或密钥加入 Git
- ❌ 不要绕过 `GlobalExceptionHandler` 自造错误格式，或给分页接口另起字段名
- ❌ 不要把多个需求批次或未通过验收的改动混进同一次提交

---

## 和 AI 协作的建议姿势

这个项目本身也是「练习用 AI 写项目」的场地。几条经验：

1. **一次一件事**。让 AI 先只做「建表 + 实体 + Repository」，跑通再继续。
   一口气让它实现整个模块，你会得到一堆看不懂的代码。
2. **先让 AI 写测试**。描述清楚输入输出，让它先写测试用例，你确认测试是对的，
   再让它写实现。测试是唯一能快速验证 AI 产出正确性的东西。
3. **要求解释 diff**。每次改完，问「为什么改这三个文件，各自的作用是什么」。
   答不上来的改动，大概率是它顺手加了不该加的东西。
4. **让它先查约定**。开新任务时，把 `AGENTS.md` 和相关的 ADR 丢给它，
   比事后 review 省事得多。
5. **架构决策自己拍板**。AI 倾向于选「最流行」的方案，但选型要看你的约束。
   它给了建议，你写 ADR，把理由固定下来。
6. **小步提交**。每个能通过的改动单独提交，出问题能精确回滚。

---

## 当前阶段的已知坑

| 坑 | 说明 |
|---|---|
| `spring-boot-maven-plugin` 必须配 `classifier=exec` | 否则 repackage 会覆盖主产物，failsafe 阶段会报 `Failed to find merged annotation for @BootstrapWith` |
| `ResponseEntityExceptionHandler` 的 logger 是 commons-logging | 不支持 `{}` 占位符，只能字符串拼接 |
| Flyway 的 `flyway_schema_history` 是 `VARCHAR` 版本列 | 取最大版本要 `CAST(version AS UNSIGNED)` |
| Docker 镜像源 `docker.m.daocloud.io` 不放行 minio | 从 `docker.1panel.live` 拉取后 retag |
| IDEA 用 Maven 3.10 导入后 0 个依赖库、满屏编译错误 | IDEA 2025.3 的 Maven 适配层只支持到 3.9.x（Maven 3.10 会报 `No implementation for ArtifactHandlerManager`）。IDEA 里 Maven home 必须选 **Bundled (3.9.11)**；命令行仍用 3.10，互不影响 |
| MyBatis-Plus 的 `updateById` 忽略 null 字段 | 想把列改回 NULL（如解除 `locked_until`）必须写显式 SQL 或用 `UpdateWrapper.set`。传 null 等于「这列不动」 |
| 当前登出的 Redis 黑名单必须先于数据库吊销 | Redis 写失败时不改数据库；数据库失败时保留黑名单，避免旧 access token 出现复活窗口；Redis 故障返回 503，不误报 401 |
| `@Transactional` 方法里抛异常会回滚副作用 | 失败计数、审计这类「必须留下」的写操作要用 `REQUIRES_NEW` 独立事务，否则随主事务一起回滚（登录失败计数踩过） |

遇到新的问题：**先查 [docs/troubleshooting.md](docs/troubleshooting.md)**（分层定位 → 日志地图 → 五步法 → 已知故障库），
解决完把「现象 / 证据 / 修法 / 验证」补进第 5 节，别只留在聊天记录里。
