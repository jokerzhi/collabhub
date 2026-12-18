-- ============================================================
-- V2001 工作空间模块：空间根表 / 空间成员
-- 归属模块：workspace      号段：2001-2999（见 ADR-0003）
-- 对应需求：FR-WS-001 创建工作空间，创建者自动成为 OWNER
-- ============================================================
--
-- 设计要点：
-- 1. workspace 是租户根，因此它自身用 id 作为租户边界，不重复增加 workspace_id；
--    workspace_member 及其他后续业务表通过 workspace_id 指向它。
-- 2. slug 的唯一性由唯一索引最终保证，应用层的随机后缀只负责降低冲突概率。
-- 3. 不建物理外键，成员与账号/空间的一致性由应用层事务和对账任务保证。
-- 4. 时间由应用层显式按 UTC 写入，不使用数据库服务器本地时间作为默认值。
-- 5. 成员移除采用软删除；重新加入时应恢复原有记录，而不是绕过唯一索引新增重复行。
-- ============================================================

CREATE TABLE workspace
(
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    name       VARCHAR(64)     NOT NULL COMMENT '空间展示名称，2-64 字符',
    slug       VARCHAR(80)     NOT NULL COMMENT '全局唯一 URL 标识，由服务端生成',
    status     VARCHAR(16)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / ARCHIVED / DELETED',
    created_at DATETIME(3)     NOT NULL COMMENT 'UTC 创建时间',
    updated_at DATETIME(3)     NOT NULL COMMENT 'UTC 更新时间',
    deleted_at DATETIME(3)     NULL COMMENT '非空表示已软删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_workspace_slug (slug),
    KEY idx_workspace_status (status, deleted_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT = '工作空间：多租户数据的根';


CREATE TABLE workspace_member
(
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    workspace_id BIGINT UNSIGNED NOT NULL COMMENT '逻辑外键 -> workspace.id',
    user_id      BIGINT UNSIGNED NOT NULL COMMENT '逻辑外键 -> user_account.id',
    role         VARCHAR(16)     NOT NULL COMMENT 'OWNER / ADMIN / MEMBER / GUEST',
    created_at   DATETIME(3)     NOT NULL COMMENT 'UTC 加入时间',
    updated_at   DATETIME(3)     NOT NULL COMMENT 'UTC 更新时间',
    deleted_at   DATETIME(3)     NULL COMMENT '非空表示已移出空间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_workspace_member_user (workspace_id, user_id),
    KEY idx_workspace_member_user (user_id, deleted_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT = '空间成员：用户在某个租户内的角色';
