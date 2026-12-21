# M2-12 项目写操作与项目成员接口契约

**需求：FR-PRJ-001、FR-PRJ-002、FR-WS-009。**

所有接口都要求 Bearer token 和 `X-Workspace-Id`。项目不存在、跨空间或对当前 GUEST 未授权时统一返回 `404 PROJECT_NOT_FOUND`。

## 有效项目角色

| 用户来源 | 有效角色与权限 |
|---|---|
| 空间 OWNER / ADMIN | 读取、修改、删除、恢复、管理成员 |
| 空间 MEMBER，无显式项目角色 | 有效角色 MEMBER，可读取和写入文档，不能修改项目资料或管理成员 |
| 项目 READER | 只读 |
| 项目 WRITER | 读取和写入文档，不能修改项目资料或管理成员 |
| 项目 MANAGER | 读取、修改、删除、恢复、管理成员 |
| 空间 GUEST | 仅存在有效项目成员记录时，按 READER / WRITER / MANAGER 授权；否则不可见 |

## 修改项目

`PATCH /api/v1/projects/{projectId}`

请求字段均可选，但至少提供一个：`name`、`description`、`icon`、`color`。约束与创建项目一致；未出现字段保持不变，服务端更新 `updatedAt`。

- 成功：`200 OK`，返回完整 ProjectView。
- 无有效修改字段：`400 VALIDATION_FAILED`。
- 有效角色不是 OWNER/ADMIN/MANAGER：`403 PROJECT_MANAGEMENT_FORBIDDEN`。

## 删除与恢复

- `DELETE /api/v1/projects/{projectId}`：成功 `204 No Content`，设置 `deleted_at`；重复删除返回 404。
- `POST /api/v1/projects/{projectId}/restore`：成功 `200 OK`，清除 `deleted_at` 并返回 ProjectView；未删除项目返回 404。
- 两者仅 OWNER/ADMIN/MANAGER 可执行；恢复授权可以读取已删除项目，但普通详情和列表始终排除已删除项目。

## 项目成员

### 列表

`GET /api/v1/projects/{projectId}/members`

成功 `200 OK`，返回按加入时间、ID 稳定排序的数组：

```json
[
  {
    "projectId": 1,
    "userId": 8,
    "role": "WRITER",
    "createdAt": "2026-12-21T07:00:00Z",
    "updatedAt": "2026-12-21T07:00:00Z"
  }
]
```

具有项目读取权限即可查看成员列表；已软删除成员不返回。

### 新增或修改角色

`PUT /api/v1/projects/{projectId}/members/{userId}`

```json
{"role": "WRITER"}
```

- 角色只允许 `READER / WRITER / MANAGER`。
- 目标用户必须是当前空间有效成员，否则 `404 WORKSPACE_MEMBER_NOT_FOUND`。
- 仅 OWNER/ADMIN/MANAGER 可执行，其他有效项目角色返回 `403 PROJECT_MANAGEMENT_FORBIDDEN`。
- 成功 `200 OK`；已存在记录则更新角色，已删除记录则恢复，重复请求不生成重复行。

### 移除成员

`DELETE /api/v1/projects/{projectId}/members/{userId}`

- 仅 OWNER/ADMIN/MANAGER 可执行。
- 成功 `204 No Content`，只设置成员 `deleted_at`，不删除空间成员或用户。
- 成员记录不存在或已删除：`404 PROJECT_MEMBER_NOT_FOUND`。

## 列表与详情变化

- 空间 OWNER/ADMIN/MEMBER 的项目分页列表保持读取当前空间全部未删除项目。
- 空间 GUEST 的分页列表只统计并返回其有效项目成员记录对应的未删除项目。
- GUEST 项目详情必须同时通过空间、项目、有效成员和软删除校验。

## 本批真实验收

1. OWNER 创建项目并加入第二名空间成员为 WRITER；WRITER 可读取项目，但修改项目和管理成员返回 403。
2. 将第二名成员提升为 MANAGER 后可修改资料、改成员、删除和恢复项目。
3. GUEST 无授权时列表为空、详情 404；授予 READER 后列表只出现授权项目，详情 200，修改返回 403。
4. 删除后详情 404、列表总数减少；恢复后详情 200。
5. MySQL 验证项目成员唯一键、角色、软删除时间和项目 `updated_at`。
