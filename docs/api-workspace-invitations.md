# FR-WS-003 / FR-WS-004 / FR-WS-005 空间邀请与成员管理接口契约

## 通用约定

- 除特别说明外，接口要求 `Authorization: Bearer {accessToken}` 和 `X-Workspace-Id: {workspaceId}`。
- 成功响应直接返回 DTO；失败使用 RFC 9457 `application/problem+json`，`code` 为稳定机器标识。
- 空间角色只能由服务端根据有效成员记录确定。跨空间、空间不存在和非成员访问统一返回 `404 WORKSPACE_NOT_FOUND`。
- 邀请邮箱在存储和比较前去除首尾空白并转为小写。邀请令牌为 32 字节加密安全随机数的 Base64URL 编码，数据库只保存 SHA-256 哈希。
- 邀请 7 天有效且只能成功接受一次。同一空间同一邮箱已有未过期、未接受、未撤销邀请时，重复请求返回原邀请且不再次发信。
- 邀请邮件在创建事务提交后发送。投递失败会撤销该邀请，使调用方可以重试，避免留下无法通过重复请求补发邮件的待处理记录。
- 改角色、移除、接受邀请和转让所有权都会锁定空间根记录，串行化成员关系变更。OWNER 只能通过所有权转让变更，保证任意时刻最多一个 OWNER。

## 1. 邀请成员

`POST /api/v1/workspaces/invitations`

要求 Bearer 和当前空间上下文。只有 OWNER、ADMIN 且本人邮箱已验证时可以邀请；受邀邮箱此时可以尚未注册。

### 请求体

| 字段 | 类型 | 必填 | 约束 |
|---|---|:--:|---|
| `email` | string | 是 | 合法邮箱，最大 254 字符；规范化后保存 |
| `role` | string | 是 | `ADMIN` / `MEMBER` / `GUEST`，不能直接邀请为 OWNER |

```json
{"email":"new-user@example.com","role":"MEMBER"}
```

### 成功响应

新邀请返回 `201 Created`；存在有效重复邀请返回 `200 OK` 和原记录，两种情况的响应字段相同。

| 字段 | 类型 | 可为 null | 含义 |
|---|---|:--:|---|
| `id` | integer | 否 | 邀请 ID |
| `workspaceId` | integer | 否 | 由当前空间上下文确定 |
| `email` | string | 否 | 规范化后的受邀邮箱 |
| `role` | string | 否 | 接受后获得的空间角色 |
| `status` | string | 否 | 固定为 `PENDING` |
| `expiresAt` | ISO-8601 时间 | 否 | UTC 过期时间，创建后 7 天 |
| `createdAt` | ISO-8601 时间 | 否 | UTC 创建时间 |

响应和日志均不包含原始令牌。邮件链接为 `{MAIL_INVITATION_URL}?token={原始令牌}`。

### 失败

| HTTP | `code` | 条件 |
|---:|---|---|
| 400 | `VALIDATION_FAILED` | 邮箱或角色字段不合法 |
| 400 | `WORKSPACE_CONTEXT_REQUIRED` | 缺少空间头 |
| 400 | `INVALID_WORKSPACE_CONTEXT` | 空间头格式不合法 |
| 401 | `AUTHENTICATION_REQUIRED` / `INVALID_ACCESS_TOKEN` | 未认证或访问令牌无效 |
| 403 | `EMAIL_VERIFICATION_REQUIRED` | 邀请者尚未验证邮箱或账号不是 ACTIVE |
| 403 | `WORKSPACE_INVITATION_FORBIDDEN` | 当前角色不是 OWNER / ADMIN |
| 404 | `WORKSPACE_NOT_FOUND` | 空间不存在、已删除或当前用户不是有效成员 |

## 2. 接受邀请

`POST /api/v1/workspaces/invitations/accept`

要求 Bearer，**不要求也不应携带 `X-Workspace-Id`**。目标空间由令牌确定；接受者必须已注册、邮箱验证完成且账号邮箱与邀请邮箱一致。

### 请求体

| 字段 | 类型 | 必填 | 约束 |
|---|---|:--:|---|
| `token` | string | 是 | 非空，最大 512 字符；合法令牌为 43 字符 Base64URL |

### 成功响应

`200 OK`，返回 `WorkspaceMemberView`：

| 字段 | 类型 | 可为 null | 含义 |
|---|---|:--:|---|
| `workspaceId` | integer | 否 | 邀请对应空间 |
| `userId` | integer | 否 | 当前认证用户 ID |
| `role` | string | 否 | 邀请指定的角色 |
| `createdAt` | ISO-8601 时间 | 否 | 首次加入时间；恢复旧成员记录时保留 |
| `updatedAt` | ISO-8601 时间 | 否 | 本次接受时间 |

消费令牌与创建或恢复成员记录在同一事务提交。曾被移出空间的用户接受新邀请时恢复原成员记录，不绕过唯一约束插入重复行。

### 失败

| HTTP | `code` | 条件 |
|---:|---|---|
| 400 | `VALIDATION_FAILED` | 令牌缺失、空白或超过 512 字符 |
| 401 | `AUTHENTICATION_REQUIRED` / `INVALID_ACCESS_TOKEN` | 未认证或访问令牌无效 |
| 403 | `EMAIL_VERIFICATION_REQUIRED` | 邀请邮箱尚无已验证的 ACTIVE 账号 |
| 403 | `INVITATION_EMAIL_MISMATCH` | 当前用户不是该邀请邮箱对应的已验证账号 |
| 409 | `WORKSPACE_MEMBER_ALREADY_EXISTS` | 当前用户已经是该空间有效成员 |
| 410 | `WORKSPACE_INVITATION_INVALID` | 令牌不存在、过期、已接受、已撤销或空间已不可用 |

不同无效令牌原因统一返回 410，不暴露邀请历史状态。

## 3. 修改成员角色

`PATCH /api/v1/workspaces/members/{userId}`

要求 Bearer 和当前空间上下文；仅 OWNER、ADMIN 可操作。路径 `userId` 必须为大于等于 1 的整数。

请求体：`{"role":"ADMIN"}`。`role` 必填，只允许 `ADMIN` / `MEMBER` / `GUEST`。

成功返回 `200 OK` 和最新 `WorkspaceMemberView`。

| HTTP | `code` | 条件 |
|---:|---|---|
| 400 | `VALIDATION_FAILED` | 角色不合法 |
| 400 | `INVALID_WORKSPACE_MEMBER_ID` | 用户 ID 格式或范围不合法 |
| 403 | `WORKSPACE_MEMBER_MANAGEMENT_FORBIDDEN` | 当前角色不是 OWNER / ADMIN |
| 404 | `WORKSPACE_MEMBER_NOT_FOUND` | 目标不是当前空间有效成员 |
| 409 | `OWNER_ROLE_TRANSFER_REQUIRED` | 目标是 OWNER，必须改用所有权转让接口 |

## 4. 移除成员

`DELETE /api/v1/workspaces/members/{userId}`

要求 Bearer 和当前空间上下文；仅 OWNER、ADMIN 可操作。成功返回 `204 No Content`，成员记录软删除，不物理删除。

失败码与修改角色一致，但目标为 OWNER 时返回 `409 WORKSPACE_OWNER_REMOVAL_FORBIDDEN`；目标不存在或已移出时返回 `404 WORKSPACE_MEMBER_NOT_FOUND`。

## 5. 转让所有权

`POST /api/v1/workspaces/ownership`

要求 Bearer 和当前空间上下文，只有当前 OWNER 可以操作。

请求体：

| 字段 | 类型 | 必填 | 约束 |
|---|---|:--:|---|
| `newOwnerId` | integer | 是 | 大于等于 1，且为当前空间的另一位有效成员 |

成功返回 `200 OK` 和原 OWNER 的最新 `WorkspaceView`，其中 `role=ADMIN`。新 OWNER 的成员角色在同一事务中改为 OWNER。

| HTTP | `code` | 条件 |
|---:|---|---|
| 400 | `VALIDATION_FAILED` | `newOwnerId` 缺失或小于 1 |
| 403 | `WORKSPACE_OWNERSHIP_TRANSFER_FORBIDDEN` | 当前用户不是 OWNER |
| 404 | `WORKSPACE_MEMBER_NOT_FOUND` | 新所有者不是当前空间有效成员 |
| 409 | `WORKSPACE_OWNERSHIP_TRANSFER_TO_SELF` | 新所有者就是当前 OWNER |

## 6. 数据与跨模块边界

`V2004` 新增 `workspace_invitation`，保存空间、规范化邮箱、角色、邀请人、令牌哈希、过期、接受、撤销和审计时间，不保存原始令牌，不建物理外键。

workspace 通过 `IdentityPort.isVerified` 校验邀请者，通过 `findVerifiedUserId` 校验接受者；不访问 identity 的账号表、实体或 Repository。邮件通过 platform 的 `MailGateway` 投递。
