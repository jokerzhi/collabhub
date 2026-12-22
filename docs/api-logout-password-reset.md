# FR-AUTH-005 / FR-AUTH-007 登出与密码重置接口契约

## 通用约定

- 成功响应不使用额外信封；失败使用 RFC 9457 `application/problem+json` 和稳定 `code`。
- access token 的 JWT 必须包含 `jti`、`sid` 和 `exp`。认证过滤器验签后先检查 Redis 黑名单，再检查数据库会话和账号状态。
- Redis key 为 `identity:access-blacklist:{jti}`，值不含用户资料，TTL 不超过 access token 剩余寿命。
- 当前登出先写黑名单再吊销数据库会话。Redis 写失败时返回 503，且不执行数据库吊销；数据库失败时黑名单项保留，客户端可以安全重试。
- Redis 黑名单读取不可用时返回 503，不把暂时性基础设施故障伪装成 401。
- 密码重置邮件令牌为 32 字节加密安全随机数的 Base64URL 编码，数据库只保存 SHA-256 哈希；30 分钟过期且只能使用一次。
- 请求和重发重置邮件对未知、未激活、已删除账号返回相同响应，不泄露账号状态。新请求会作废该用户此前未消费的重置令牌。
- 重置密码、消费令牌和吊销该用户全部会话在同一事务提交。SMTP 在事务提交后调用，失败不影响已签发记录，再次请求可生成新令牌。

## 1. 当前设备登出

`DELETE /api/v1/identity/sessions/current`

要求 `Authorization: Bearer {accessToken}`，不需要请求体或空间上下文。目标会话由 token 的 `sid` 确定，不能由客户端指定。

成功返回 `204 No Content`。当前 access token 的 `jti` 写入 Redis 黑名单，并吊销当前数据库会话；其他设备会话保持不变。重复请求使用旧 token 时返回 401。

| HTTP | `code` | 条件 |
|---:|---|---|
| 401 | `AUTHENTICATION_REQUIRED` / `INVALID_ACCESS_TOKEN` | 未认证或令牌无效、已吊销 |
| 503 | `ACCESS_TOKEN_BLACKLIST_UNAVAILABLE` | Redis 黑名单读写不可用；当前登出未执行数据库吊销 |

## 2. 全设备登出

`DELETE /api/v1/identity/sessions`

要求 Bearer，不需要请求体或空间上下文。成功返回 `204 No Content`，吊销当前用户所有有效数据库会话。所有设备的 access token 因会话检查立即失效，refresh token 也不能再轮换。

失败响应同当前设备登出；全设备吊销不逐个枚举或保存其他设备的 jti。

## 3. 请求密码重置邮件

`POST /api/v1/identity/password-reset/requests`

公开接口，不需要 Bearer 或空间上下文。

请求体：

| 字段 | 类型 | 必填 | 约束 |
|---|---|:--:|---|
| `email` | string | 是 | 合法邮箱，最大 254 字符；查询前去除首尾空白并转小写 |

成功返回 `202 Accepted`：

```json
{"status":"ACCEPTED"}
```

只有未删除的 ACTIVE 账号会生成令牌并收到邮件。未知、PENDING、禁用和已删除邮箱返回相同 202，不发送邮件。

邮件链接为 `{MAIL_PASSWORD_RESET_URL}?token={原始令牌}`。原始令牌不出现在 API 响应或日志中。

| HTTP | `code` | 条件 |
|---:|---|---|
| 400 | `VALIDATION_FAILED` | 邮箱缺失、格式错误或超过 254 字符 |

## 4. 确认密码重置

`POST /api/v1/identity/password-reset/confirm`

公开接口，不需要 Bearer 或空间上下文。

| 字段 | 类型 | 必填 | 约束 |
|---|---|:--:|---|
| `token` | string | 是 | 非空，最大 512 字符；合法令牌为 43 字符 Base64URL |
| `newPassword` | string | 是 | 8–128 字符，同时包含字母和数字 |

成功返回 `204 No Content`。密码更新为 Argon2id 哈希，令牌被消费，该用户全部会话被吊销。旧密码和所有旧 refresh token 均不能继续使用。

| HTTP | `code` | 条件 |
|---:|---|---|
| 400 | `VALIDATION_FAILED` | 字段缺失或长度不合法 |
| 400 | `WEAK_PASSWORD` | 新密码不同时包含字母和数字 |
| 410 | `PASSWORD_RESET_TOKEN_INVALID` | 令牌不存在、过期、已消费或已被新请求替换 |

不同无效令牌原因统一返回 410，不暴露令牌历史状态。
