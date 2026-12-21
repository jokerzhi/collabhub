# FR-PRJ-001 创建项目接口契约

本次只交付“创建项目”，项目查询、修改、成员和回收站由后续小步实现。

- **方法**：`POST`
- **URL**：`/api/v1/projects`
- **认证**：`Authorization: Bearer <accessToken>`
- **空间上下文**：必须携带 `X-Workspace-Id: <workspaceId>`
- **权限**：当前空间的 `OWNER`、`ADMIN`、`MEMBER`；`GUEST` 只读，不能创建
- **成功响应**：`201 Created`，`Location: /api/v1/projects/{id}`

## 请求体

`Content-Type: application/json`

| 字段 | 类型 | 必填 | 默认值 | 约束 |
|---|---|:---:|---|---|
| `name` | string | 是 | — | 非空白，1–64 个字符；服务端去除首尾空白 |
| `description` | string | 否 | `""` | 可为 null，最长 500 个字符；服务端去除首尾空白 |
| `icon` | string | 否 | `"📁"` | 可为 null，最长 32 个字符；空白时采用默认值 |
| `color` | string | 否 | `"#4F46E5"` | 可为 null，格式为 `#RRGGBB`；响应统一大写 |

请求体不包含 `workspaceId`、`createdBy`、状态或时间；这些字段全部由服务端根据认证与空间上下文生成。

```json
{
  "name": "产品文档",
  "description": "需求与设计资料",
  "icon": "📚",
  "color": "#2563EB"
}
```

## 成功响应字段

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | number | 项目 ID |
| `workspaceId` | number | 从已验证空间上下文取得的租户 ID |
| `name` | string | 规范化后的项目名称 |
| `description` | string | 项目描述，未填写时为空字符串 |
| `icon` | string | 项目图标，未填写时为 `📁` |
| `color` | string | 大写十六进制颜色 |
| `createdBy` | number | 当前认证用户 ID |
| `createdAt` | string | UTC ISO-8601 创建时间 |
| `updatedAt` | string | 创建时与 `createdAt` 相同 |

```json
{
  "id": 1,
  "workspaceId": 3,
  "name": "产品文档",
  "description": "需求与设计资料",
  "icon": "📚",
  "color": "#2563EB",
  "createdBy": 8,
  "createdAt": "2026-12-21T06:00:00Z",
  "updatedAt": "2026-12-21T06:00:00Z"
}
```

## 错误响应

统一使用 `application/problem+json`。

| 场景 | HTTP | `code` |
|---|---:|---|
| 未认证 | 401 | `AUTHENTICATION_REQUIRED` |
| access token 无效或会话已吊销 | 401 | `INVALID_ACCESS_TOKEN` |
| 缺少 `X-Workspace-Id` | 400 | `WORKSPACE_CONTEXT_REQUIRED` |
| 空间 ID 不是正整数 | 400 | `INVALID_WORKSPACE_CONTEXT` |
| 空间不存在或当前用户不是有效成员 | 404 | `WORKSPACE_NOT_FOUND` |
| 当前成员角色为 `GUEST` 或其他未知只读角色 | 403 | `PROJECT_CREATION_FORBIDDEN` |
| 请求字段为空、超长或颜色格式错误 | 400 | `VALIDATION_FAILED`，`errors` 包含字段错误 |

## 验收路径

1. 注册并登录，创建工作空间，取得空间 ID。
2. 携带该空间请求头创建项目，断言 201、Location 和全部公开字段。
3. 直接查询 MySQL，确认 `project.workspace_id` 等于当前空间、`created_by` 等于当前用户，时间按 UTC 保存。
4. 缺少空间请求头时返回 400。
5. 其他用户提交同一空间 ID 时返回 404，且不能写入项目。
6. 手工构造 `GUEST` 成员后请求创建，返回 403。
