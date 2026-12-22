-- ============================================================
-- V1004 身份模块：密码重置令牌
-- 对应需求：FR-AUTH-007
-- ============================================================
-- 1. 原始令牌只存在于邮件中，数据库保存 SHA-256 哈希，拖库不能直接重置密码。
-- 2. 新请求通过 invalidated_at 作废旧令牌，consumed_at 保证一次性消费。
-- 3. 不设置 (user_id) 唯一索引：保留历史令牌才能区分审计记录并可靠拒绝旧链接。
-- 4. 密码更新、消费和会话吊销由 Service 同一事务完成；本表不建物理外键。

CREATE TABLE password_reset
(
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id        BIGINT UNSIGNED NOT NULL COMMENT '逻辑外键 -> user_account.id',
    token_hash     CHAR(64)        NOT NULL COMMENT '原始重置令牌的 SHA-256 十六进制摘要',
    expires_at     DATETIME(3)     NOT NULL COMMENT 'UTC 过期时间，签发后 30 分钟',
    consumed_at    DATETIME(3)     NULL COMMENT '非空表示已成功重置，不允许重放',
    invalidated_at DATETIME(3)     NULL COMMENT '被后续重置请求替换的时间',
    created_at     DATETIME(3)     NOT NULL COMMENT 'UTC 创建时间',
    updated_at     DATETIME(3)     NOT NULL COMMENT 'UTC 更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_password_reset_token (token_hash),
    KEY idx_password_reset_user (user_id, consumed_at, invalidated_at),
    KEY idx_password_reset_expiry (expires_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT = '密码重置：30 分钟一次性哈希令牌';
