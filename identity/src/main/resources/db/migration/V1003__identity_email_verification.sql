-- FR-AUTH-002：邮箱验证令牌与投递状态。
-- 原始令牌绝不落库；token_hash 的唯一约束防止同一摘要对应多条记录。
-- consumed_at 保证一次性，invalidated_at 让重发后的旧链接立即失效。
-- 投递状态独立于账号事务保存，SMTP 故障后仍可通过 resend 生成新令牌重试。
-- 不建物理外键，与 identity 既有归档和分库策略一致。

CREATE TABLE email_verification
(
    id                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id               BIGINT UNSIGNED NOT NULL COMMENT '逻辑外键 -> user_account.id',
    token_hash            CHAR(64)        NOT NULL COMMENT '原始令牌的 SHA-256 十六进制摘要',
    expires_at            DATETIME(3)     NOT NULL COMMENT 'UTC 过期时间，签发后 24 小时',
    consumed_at           DATETIME(3)     NULL COMMENT '成功消费时间，非空后不可再次验证',
    invalidated_at        DATETIME(3)     NULL COMMENT '被新令牌替换的时间',
    delivery_status       VARCHAR(16)     NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING 待投递 / SENT 已交 SMTP / FAILED 可重试失败',
    delivery_attempted_at DATETIME(3)     NULL COMMENT '最近一次 SMTP 投递尝试时间',
    delivered_at          DATETIME(3)     NULL COMMENT 'SMTP 接受邮件的时间，不代表用户已读',
    delivery_error        VARCHAR(500)    NULL COMMENT '不含令牌和凭据的失败摘要，供排障与重试',
    created_at            DATETIME(3)     NOT NULL,
    updated_at            DATETIME(3)     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_email_verification_token (token_hash),
    KEY idx_email_verification_user (user_id, consumed_at, invalidated_at),
    KEY idx_email_verification_delivery (delivery_status, updated_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT = '邮箱验证：哈希令牌、一次性状态和 SMTP 投递结果';
