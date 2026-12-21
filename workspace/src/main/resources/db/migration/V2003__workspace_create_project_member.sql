-- V2003 项目成员与项目级 RBAC
-- workspace_id 是租户根；project_id 与 user_id 唯一约束同时支撑 upsert 和恢复。
CREATE TABLE project_member
(
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    workspace_id BIGINT UNSIGNED NOT NULL COMMENT '逻辑外键 -> workspace.id，租户隔离根',
    project_id   BIGINT UNSIGNED NOT NULL COMMENT '逻辑外键 -> project.id',
    user_id      BIGINT UNSIGNED NOT NULL COMMENT '逻辑外键 -> user_account.id',
    role         VARCHAR(16)     NOT NULL COMMENT 'READER / WRITER / MANAGER',
    created_at   DATETIME(3)     NOT NULL COMMENT 'UTC 加入时间',
    updated_at   DATETIME(3)     NOT NULL COMMENT 'UTC 更新时间',
    deleted_at   DATETIME(3)     NULL COMMENT '非空表示已移出项目',
    PRIMARY KEY (id),
    UNIQUE KEY uk_project_member_user (project_id, user_id),
    KEY idx_project_member_workspace_user (workspace_id, user_id, deleted_at),
    KEY idx_project_member_project (project_id, deleted_at, created_at, id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目成员：空间用户在项目内的覆盖权限';
