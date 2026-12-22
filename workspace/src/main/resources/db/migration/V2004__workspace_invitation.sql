-- ============================================================
-- V2004 工作空间模块：邮件邀请
-- 对应需求：FR-WS-003 / FR-WS-004 / FR-WS-005
-- ============================================================
-- 1. 邀请可以先于注册创建，因此保存规范化 email，不强制 invited_user_id。
-- 2. 原始令牌只存在于邮件中；数据库仅保存 SHA-256，拖库不能直接换出邀请链接。
-- 3. 不使用 (workspace_id, email) 全量唯一索引：过期、撤销和重新邀请需要保留历史。
--    待处理邀请的唯一性由空间行锁 + 应用查询保证，避免 MySQL 部分索引缺失造成误设计。
-- 4. accepted_at / revoked_at 区分一次性消费和投递失败撤销；过期由 expires_at 判断。
-- 5. 不建物理外键，保持既有分库、归档与软删除策略。

CREATE TABLE workspace_invitation
(
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    workspace_id BIGINT UNSIGNED NOT NULL COMMENT '逻辑外键 -> workspace.id，邀请的租户边界',
    email        VARCHAR(254)    NOT NULL COMMENT '去除首尾空白并转小写的受邀邮箱',
    role         VARCHAR(16)     NOT NULL COMMENT 'ADMIN / MEMBER / GUEST；OWNER 只能走转让',
    invited_by   BIGINT UNSIGNED NOT NULL COMMENT '逻辑外键 -> user_account.id，记录邀请人',
    token_hash   CHAR(64)        NOT NULL COMMENT '原始邀请令牌的 SHA-256 十六进制摘要',
    expires_at   DATETIME(3)     NOT NULL COMMENT 'UTC 过期时间，签发后 7 天',
    accepted_at  DATETIME(3)     NULL COMMENT '非空表示已成功接受，不允许重放',
    revoked_at   DATETIME(3)     NULL COMMENT '非空表示已撤销；投递失败时用于允许重新邀请',
    created_at   DATETIME(3)     NOT NULL COMMENT 'UTC 创建时间',
    updated_at   DATETIME(3)     NOT NULL COMMENT 'UTC 更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_workspace_invitation_token (token_hash),
    KEY idx_workspace_invitation_pending (workspace_id, email, expires_at),
    KEY idx_workspace_invitation_inviter (invited_by)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT = '空间邮件邀请：哈希令牌、角色和一次性接受状态';
