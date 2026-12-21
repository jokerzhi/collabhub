# FR-PRJ-001 项目详情接口契约

- **内部任务编号**：M2-11
- **方法**：`GET`
- **URL**：`/api/v1/projects/{projectId}`
- **认证**：`Authorization: Bearer <accessToken>`
- **空间上下文**：必须携带 `X-Workspace-Id: <workspaceId>`
- **成功响应**：`200 OK`

## 路径参数

| 参数 | 类型 | 约束 |
|---|---|---|
| `projectId` | integer | 大于等于 1 的整数；由项目创建接口返回 |

## 权限与数据范围

- `OWNER`、`ADMIN`、`MEMBER`：可以读取当前空间内指定且未删除的项目。
- `GUEST`：仅具有有效项目成员记录时可按项目角色读取；无授权统一返回 `404 PROJECT_NOT_FOUND`。
- 非空间成员：由空间上下文过滤器返回 `404 WORKSPACE_NOT_FOUND`。
- 项目不属于当前空间、不存在或 `deleted_at IS NOT NULL`：统一返回 `404 PROJECT_NOT_FOUND`。
- 查询必须同时限定 `id`、`workspace_id` 和 `deleted_at IS NULL`，不能先按 ID 读取再判断是否跨空间。

## 成功响应

返回与创建项目一致的 `ProjectView`：

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | number | 项目 ID |
| `workspaceId` | number | 当前空间 ID |
| `name` | string | 项目名称 |
| `description` | string | 项目描述 |
| `icon` | string | 项目图标 |
| `color` | string | `#RRGGBB` 颜色 |
| `createdBy` | number | 创建者用户 ID |
| `createdAt` | string | UTC ISO-8601 创建时间 |
| `updatedAt` | string | UTC ISO-8601 更新时间 |

## 错误响应

| 场景 | HTTP | `code` |
|---|---:|---|
| 未认证 | 401 | `AUTHENTICATION_REQUIRED` |
| access token 无效或会话已吊销 | 401 | `INVALID_ACCESS_TOKEN` |
| `projectId` 非数字、溢出或小于 1 | 400 | `INVALID_PROJECT_ID` |
| 缺少 `X-Workspace-Id` | 400 | `WORKSPACE_CONTEXT_REQUIRED` |
| 空间 ID 不是正整数 | 400 | `INVALID_WORKSPACE_CONTEXT` |
| 空间不存在或当前用户不是有效成员 | 404 | `WORKSPACE_NOT_FOUND` |
| 项目不存在、已删除、属于其他空间或对 GUEST 不可见 | 404 | `PROJECT_NOT_FOUND` |

## 验收路径

1. 在当前空间创建项目，读取详情并断言全部公开字段。
2. 使用另一个空间上下文读取该项目，返回 `PROJECT_NOT_FOUND`。
3. 非空间成员请求时返回 `WORKSPACE_NOT_FOUND`。
4. 将项目标记为软删除后读取，返回 `PROJECT_NOT_FOUND`。
5. GUEST 请求时返回 `PROJECT_NOT_FOUND`，且不泄露项目字段。
6. 使用非数字和负数项目 ID，返回 `INVALID_PROJECT_ID`。
