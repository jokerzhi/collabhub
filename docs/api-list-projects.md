# FR-PRJ-001 项目分页列表接口契约

- **方法**：`GET`
- **URL**：`/api/v1/projects`
- **认证**：`Authorization: Bearer <accessToken>`
- **空间上下文**：必须携带 `X-Workspace-Id: <workspaceId>`
- **成功响应**：`200 OK`

## 查询参数

| 参数 | 类型 | 必填 | 默认值 | 约束 |
|---|---|:---:|---:|---|
| `page` | integer | 否 | `1` | 页码，从 1 开始 |
| `size` | integer | 否 | `20` | 每页数量，1–100 |

请求不接受 `workspaceId` 查询参数；租户只从经过成员校验的 `X-Workspace-Id` 上下文取得。

## 权限与数据范围

- `OWNER`、`ADMIN`、`MEMBER`：读取当前空间内全部未删除项目。
- `GUEST`：只返回其有效项目成员记录对应的未删除项目；无授权时 `total=0` 和空 `records`。
- 非空间成员：返回 404，不能通过响应区分空间是否存在。
- `deleted_at IS NOT NULL` 的项目不进入 `total` 或 `records`。

## 排序与翻页

- 固定排序：`created_at DESC, id DESC`。
- `id` 作为唯一兜底排序键，避免同一毫秒创建的项目在翻页时重复或遗漏。
- `total` 是当前空间内符合条件的总数，不受页码影响。
- 超出末页时正常返回 200 和空 `records`，不报错。

## 成功响应

| 字段 | 类型 | 说明 |
|---|---|---|
| `page` | number | 当前页码 |
| `size` | number | 当前每页数量 |
| `total` | number | 符合条件的项目总数 |
| `records` | array | 当前页项目，空页返回 `[]` |

`records` 中每项使用与创建项目一致的 `ProjectView` 字段：`id`、`workspaceId`、`name`、`description`、`icon`、`color`、`createdBy`、`createdAt`、`updatedAt`。

```json
{
  "page": 1,
  "size": 2,
  "total": 3,
  "records": [
    {
      "id": 3,
      "workspaceId": 7,
      "name": "最新项目",
      "description": "",
      "icon": "📁",
      "color": "#4F46E5",
      "createdBy": 17,
      "createdAt": "2026-12-21T07:00:00Z",
      "updatedAt": "2026-12-21T07:00:00Z"
    }
  ]
}
```

## 错误响应

| 场景 | HTTP | `code` |
|---|---:|---|
| 未认证 | 401 | `AUTHENTICATION_REQUIRED` |
| access token 无效或会话已吊销 | 401 | `INVALID_ACCESS_TOKEN` |
| 缺少 `X-Workspace-Id` | 400 | `WORKSPACE_CONTEXT_REQUIRED` |
| 空间 ID 不是正整数 | 400 | `INVALID_WORKSPACE_CONTEXT` |
| 空间不存在或当前用户不是有效成员 | 404 | `WORKSPACE_NOT_FOUND` |
| 页码不是正整数、size 非数字或超出 1–100 | 400 | `VALIDATION_FAILED` |

## 验收路径

1. 在当前空间连续创建三个项目。
2. 请求 `page=1&size=2`，断言总数为 3、两条记录按 ID 倒序排列。
3. 请求 `page=2&size=2`，断言只剩最早项目；请求第三页返回空数组。
4. 请求 `size=101` 和非数字页码，均返回 `400 VALIDATION_FAILED`。
5. 其他空间用户请求返回 404；无授权 GUEST 返回空分页，有授权 GUEST 只看见授权项目。
6. 查询 MySQL，确认分页 SQL 带租户和软删除条件，并使用唯一 ID 兜底排序。
