# CollabHub 开发环境基线 v4

> 更新：2026-12-22　系统：Windows 11 x64　工作目录：`D:\code\collabhub`
>
> 状态：**当前后端环境已验证可用**。JDK、Maven、MySQL、Mailpit 和 IDEA 均已完成真实启动验证。

## 1. 当前安装

| 组件 | 版本 | 位置 / 配置 | 状态 |
|---|---|---|---|
| JDK | Temurin 25.0.5.1 LTS | `D:\工具\jdk-25.0.5.1+2` | 已验证 |
| Maven | 3.10.0 | `D:\工具\apache-maven-3.10.0` | 已验证 |
| Maven 本地仓库 | — | `D:\工具\maven-repository` | 阿里云 central 镜像 |
| MySQL | 8.0.35 | `D:\工具\mysql-8.0.35-winx64` | Windows 服务运行中 |
| Mailpit | 1.35.1 | `D:\工具\mailpit`；SMTP 1025、Web 8025 | 真实注册、重发和故障恢复已验证 |
| Redis | 本机现有服务；CI 为 7.4 | `127.0.0.1:6379`；开发密码默认空 | jti 黑名单和 TTL 已验证 |
| IntelliJ IDEA | 2026.3.2 | 项目 SDK 使用 Temurin 25 | Maven 导入和应用运行已验证 |
| Git | 系统安装 | 远程仓库使用 HTTPS | 可用 |

用户级环境变量已配置：

- `JAVA_HOME=D:\工具\jdk-25.0.5.1+2`
- `MAVEN_HOME=D:\工具\apache-maven-3.10.0`
- Java、Maven、MySQL 的 `bin` 目录已加入用户 `Path`
- Maven 用户设置：`C:\Users\admin\.m2\settings.xml`

## 2. MySQL Windows 服务

| 项 | 值 |
|---|---|
| 服务名 | `CollabHubMySQL8` |
| 启动类型 | Automatic |
| 地址 | `127.0.0.1:3306` |
| 数据库 | `collabhub` |
| 应用账号 | `collabhub` |
| 配置文件 | `D:\工具\mysql-8.0.35-winx64\my.ini` |
| 数据目录 | `D:\工具\mysql-8.0.35-winx64\data` |
| root 凭据 | `D:\工具\mysql-root-credentials.txt`，仅当前 Windows 用户可访问 |

MySQL 只监听本机地址，数据库时区为 UTC。应用使用专用账号，不使用 root。

由于 MySQL 配置文件对中文路径存在编码兼容问题，运行时使用目录联接：

```text
D:\tools-runtime\mysql-8.0.35 → D:\工具\mysql-8.0.35-winx64
```

真实程序和数据仍在 `D:\工具`。服务安装脚本和结果保存在：

- `D:\工具\install-mysql-service.ps1`
- `D:\工具\mysql-service-install-result.txt`

常用检查：

```powershell
Get-Service CollabHubMySQL8
```

启动、停止或修改 Windows 服务需要管理员权限。日常开发不需要重复安装服务。

## 3. 构建、启动和验证

```powershell
cd D:\code\collabhub

# 无 Docker：单元测试 + Modulith + ArchUnit
.\mvnw.cmd test

# 完整 Reactor 打包
.\mvnw.cmd package -DskipTests

# 启动本机 SMTP；Web 邮件箱为 http://localhost:8025
D:\工具\mailpit\mailpit.exe --smtp 127.0.0.1:1025 --listen 127.0.0.1:8025 --database D:\工具\mailpit\mailpit.db

# 另开终端启动应用
java -jar app\target\app-0.1.0-SNAPSHOT-exec.jar

# 验证
curl http://localhost:8080/actuator/health
curl http://localhost:8080/api/v1/system/info
```

当前已验证 Java `25.0.5.1`、MySQL `8.0.35`、Mailpit `1.35.1`；数据库最高 Flyway 版本为 `2004`，identity 已执行 `1004`。健康检查中的数据库、Redis 和邮件组件均为 `UP`。

`verify` 中的 `*IT` 使用 Testcontainers，需要 Docker。当前本地开发只执行 `test`；GitHub CI 的 runner 提供 Docker，负责完整集成测试。

## 4. 配置环境

| 环境 | 文件 | 激活方式 |
|---|---|---|
| 开发 | `app/src/main/resources/application-dev.yml` | 默认，或 `SPRING_PROFILES_ACTIVE=dev` |
| 测试 | `app/src/main/resources/application-test.yml` | 每个 `*IT` 在 `@SpringBootTest` 中显式设置 `spring.profiles.active=test` |
| 生产 | `app/src/main/resources/application-prod.yml` | 显式 `SPRING_PROFILES_ACTIVE=prod` |

生产环境必须提供：

- `DB_URL`
- `DB_USER`
- `DB_PASSWORD`
- `JWT_SECRET`
- `APP_CORS_ALLOWED_ORIGINS`
- `MAIL_HOST`、`MAIL_PORT`
- `MAIL_USERNAME`、`MAIL_PASSWORD`
- `MAIL_FROM`
- `MAIL_VERIFICATION_URL`（前端验证页面地址，服务端会附加 `?token=`）
- `MAIL_INVITATION_URL`（前端空间邀请接受页面地址，服务端会附加 `?token=`）
- `MAIL_PASSWORD_RESET_URL`（前端密码重置页面地址，服务端会附加 `?token=`）
- `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`

开发环境默认连接 `127.0.0.1:1025`，无需 SMTP 账号；测试环境禁用真实外部投递，由集成测试替换邮件网关。生产配置不提供源码默认口令，不输出开发 SQL 日志，健康检查不展示组件详情。真实密钥放环境变量或本地 `.env`，不得提交到 Git。

## 5. IDEA 配置

1. 打开 `D:\code\collabhub`
2. Project SDK 选择注册的 `25`，对应 `D:\工具\jdk-25.0.5.1+2`
3. 等待 Maven 导入完成，确认 `app / platform / identity / workspace / document` 模块均存在
4. 使用 `.run/CollabHub.run.xml` 中的 `CollabHub` 配置运行
5. 如果 8080 被其他 JAR 实例占用，先停止旧实例

IDEA 的 Maven 导入使用 IDE 兼容机制；命令行构建统一使用仓库的 Maven Wrapper。遇到 0 个依赖库等导入问题先查 [排障手册](troubleshooting.md)，不要直接重装 IDE 或清空缓存。

## 6. 技术引入阶段

| 阶段 | 技术 |
|---|---|
| M1 | Maven Wrapper、Flyway、Spring Modulith、ArchUnit、Testcontainers、OpenTelemetry 骨架 |
| M2 当前 | Spring Security、JWT、Argon2id、MyBatis-Plus、SMTP/Mailpit、多租户模型 |
| M2 后续 | RBAC + ABAC、文档版本、附件、审计 |
| M3 | Vue 3、TypeScript、Vite、WebSocket、Yjs、MySQL ngram、RabbitMQ |
| M4 | Spring AI、RAG、Qdrant、OpenAPI、管理后台 |
| M5/M6 | 完整可观测性、压测、备份恢复和容器化部署 |

技术按业务阶段引入。当前本地后端运行需要 JDK 25、Maven Wrapper、MySQL 8；注册、邀请和密码重置邮件验收还需要 Mailpit；登出及受保护接口需要 Redis。当前本地验收不使用 Docker，CI 使用 MySQL 8.0.35 和 Redis 7.4 Testcontainers。

## 7. 排障入口

- IDEA、构建、运行和中间件分层方法：[docs/troubleshooting.md](troubleshooting.md)
- 测试分层与模板：[docs/testing.md](testing.md)
- 接口、分页、环境、提交和 AI 协作规则：[AGENTS.md](../AGENTS.md)
