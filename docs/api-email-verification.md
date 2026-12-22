# FR-AUTH-002 邮箱验证接口契约

## 通用约定

- 两个接口均无需 `Authorization`，也不属于任何 `workspace_id` 上下文。
- 请求和成功响应使用 `application/json`；失败响应使用 RFC 9457 `application/problem+json`。
- 原始验证令牌是 32 字节加密安全随机数的 Base64URL 编码，共 43 个字符；数据库只保存 SHA-256 十六进制哈希。
- 验证链接 24 小时有效且只能成功使用一次。重发会立即使该用户此前所有未消费令牌失效。
- 注册事务提交后才发送邮件。SMTP 失败不回滚账号和待发送记录，调用方可通过重发接口重试；任何响应、日志和邮件均不得包含密码或 access token。

## 1. 确认邮箱验证

`POST /api/v1/identity/email-verification/confirm`

### 请求体

| 字段 | 类型 | 必填 | 约束 | 示例 |
|---|---|:--:|---|---|
| `token` | string | 是 | 非空，最大 512 字符；合法令牌为 43 字符 Base64URL | `8J...` |

```json
{"token":"43-character-base64url-token"}
```

### 成功响应

`200 OK`

| 字段 | 类型 | 可为 null | 含义 |
|---|---|:--:|---|
| `status` | string | 否 | 固定为 `ACTIVE` |
| `emailVerifiedAt` | ISO-8601 时间 | 否 | UTC 验证完成时间 |

```json
{"status":"ACTIVE","emailVerifiedAt":"2026-12-22T00:20:00Z"}
```

确认后用户状态从 `PENDING` 变为 `ACTIVE`，同时写入 `user_account.email_verified_at` 并消费对应令牌。

### 失败

| HTTP | `code` | 条件 |
|---:|---|---|
| 400 | `VALIDATION_FAILED` | `token` 缺失、空白或超过 512 字符 |
| 410 | `EMAIL_VERIFICATION_TOKEN_INVALID` | 令牌不存在、已过期、已消费、已被重发替换，或账号状态不允许验证 |

不同无效原因使用相同响应，避免把令牌状态变成账号探测信息。

## 2. 重发验证邮件

`POST /api/v1/identity/email-verification/resend`

### 请求体

| 字段 | 类型 | 必填 | 约束 | 示例 |
|---|---|:--:|---|---|
| `email` | string | 是 | 合法邮箱，最大 254 字符；查询前去除首尾空格并转小写 | `user@example.com` |

```json
{"email":"user@example.com"}
```

### 成功响应

`202 Accepted`

| 字段 | 类型 | 可为 null | 含义 |
|---|---|:--:|---|
| `status` | string | 否 | 固定为 `ACCEPTED`，不表示邮件已送达 |
| `emailVerifiedAt` | ISO-8601 时间 | 是 | 本操作固定为 null，JSON 中省略 |

```json
{"status":"ACCEPTED"}
```

只有存在且状态为 `PENDING` 的账号才会生成新令牌并发送邮件。未知邮箱、已删除账号和已验证账号返回完全相同的 `202` 响应，且不发送邮件。

### 失败

| HTTP | `code` | 条件 |
|---:|---|---|
| 400 | `VALIDATION_FAILED` | `email` 缺失、格式错误或超过 254 字符 |

SMTP 不可用仍返回 `202`，服务端记录 `FAILED` 投递状态和可重试错误摘要；不会向调用方返回原始令牌。

## 3. 注册接口新增副作用

既有 `POST /api/v1/identity/users` 的请求、响应和错误码保持不变。注册成功仍返回 `201` 和 `PENDING` 用户；事务提交后向注册邮箱发送一封验证邮件。

邮件正文包含验证地址：`{MAIL_VERIFICATION_URL}?token={原始令牌}`。M2 阶段由客户端从链接提取 `token` 并调用本契约的确认接口；前端页面在 M3 接入。

## 4. 跨模块端口

`IdentityPort.isVerified(long userId)` 仅对未删除、`ACTIVE` 且 `email_verified_at` 非空的账号返回 `true`。`IdentityPort.findVerifiedUserId(String email)` 使用同样条件按规范化邮箱查询，找不到时返回 `Optional.empty()`。workspace 只能通过该端口识别已验证用户。
