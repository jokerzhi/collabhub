# FR-AUTH-006 修改密码接口契约

- **方法**：`POST`
- **URL**：`/api/v1/identity/users/me/password`
- **认证**：必须携带有效 `Authorization: Bearer <accessToken>`；不需要 `X-Workspace-Id`
- **成功响应**：`204 No Content`，无响应体

## 请求体

`Content-Type: application/json`

| 字段 | 类型 | 必填 | 约束 |
|---|---|:---:|---|
| `currentPassword` | string | 是 | 非空白，最长 128 个字符；必须与当前密码一致 |
| `newPassword` | string | 是 | 8–128 个字符，至少包含一个字母和一个数字 |

```json
{
  "currentPassword": "Passw0rd!",
  "newPassword": "NewPassw0rd!"
}
```

## 成功后的会话语义

- 当前 access token 所属的会话保持有效，客户端无需重新登录。
- 该用户的其他会话全部以 `PASSWORD_CHANGED` 原因吊销；其 access token 和 refresh token 立即失效。
- 凭证更新与其他会话吊销在同一事务内完成，任一步骤失败都整体回滚。
- 新密码只保存 Argon2id 哈希；请求、响应和日志均不返回密码或密码哈希。

## 错误响应

所有错误均使用 `application/problem+json`，并包含稳定的 `code` 和排障用 `traceId`。

| 场景 | HTTP | `code` |
|---|---:|---|
| 缺少 access token | 401 | `AUTHENTICATION_REQUIRED` |
| access token 无效、过期或所属会话已吊销 | 401 | `INVALID_ACCESS_TOKEN` |
| 旧密码不匹配 | 401 | `INVALID_CURRENT_PASSWORD` |
| 必填字段为空或长度越界 | 400 | `VALIDATION_FAILED`，`errors` 包含字段错误 |
| 新密码不满足字母与数字组合规则 | 400 | `WEAK_PASSWORD` |

## 验收路径

1. 同一账号登录两次，得到两组双令牌。
2. 使用第一组 access token 和正确旧密码修改密码，响应为 204。
3. 第一组 access token 仍可读取当前用户；第二组 access token 返回 401。
4. 第二组 refresh token 返回 `401 INVALID_REFRESH_TOKEN`。
5. 旧密码登录返回 `401 INVALID_CREDENTIALS`，新密码登录返回 200。
6. 使用错误旧密码修改时返回 `401 INVALID_CURRENT_PASSWORD`，原密码和当前会话保持有效。
