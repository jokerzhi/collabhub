-- ============================================================
-- V2002 工作空间模块：项目根表
-- 归属模块：workspace      对应需求：FR-PRJ-001 创建项目
-- ============================================================
-- 1. workspace_id 是每个项目的租户边界，后续所有项目查询必须显式限制该列。
-- 2. created_by 只表示创建者，不替代空间角色或将来的项目成员授权。
-- 3. deleted_at 为回收站预留，本项目不物理删除业务数据。
-- 4. 不建物理外键，空间、用户与项目的一致性由应用层事务和后续对账保证。
-- 5. 时间由应用层按 UTC 写入；展示资料默认值同样由应用层统一处理。
-- ============================================================

CREATE TABLE project
(
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    workspace_id BIGINT UNSIGNED NOT NULL COMMENT '逻辑外键 -> workspace.id，租户隔离根',
    name         VARCHAR(64)     NOT NULL COMMENT '项目展示名称，1-64 字符',
    description  VARCHAR(500)    NOT NULL COMMENT '项目描述，未填写时为空字符串',
    icon         VARCHAR(32)     NOT NULL COMMENT '项目图标或 emoji，由应用层提供默认值',
    color        CHAR(7)         NOT NULL COMMENT '#RRGGBB，应用层统一保存大写',
    created_by   BIGINT UNSIGNED NOT NULL COMMENT '逻辑外键 -> user_account.id，仅记录创建者',
    created_at   DATETIME(3)     NOT NULL COMMENT 'UTC 创建时间',
    updated_at   DATETIME(3)     NOT NULL COMMENT 'UTC 更新时间',
    deleted_at   DATETIME(3)     NULL COMMENT '非空表示进入回收站',
    PRIMARY KEY (id),
    KEY idx_project_workspace_active (workspace_id, deleted_at, created_at, id),
    KEY idx_project_creator (created_by)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT = '项目：工作空间内承载文档的协作单元';
