-- ============================================================
-- V1002 身份模块：refresh token 一次性轮换与重放检测
-- 归属模块：identity      对应需求：FR-AUTH-004
-- ============================================================
-- 旧会话记录不能直接覆盖 refresh_token_hash：否则旧哈希从数据库消失，
-- 就无法区分“随机无效令牌”和“已被轮换的旧令牌遭到重放”。
-- 这里保留旧哈希，并记录新会话 ID 与吊销原因；检测到 ROTATED 记录被再次使用时，
-- 应用层吊销该用户的全部会话。仍不建物理外键，轮换由同一事务保证。
-- ============================================================

ALTER TABLE user_session
    ADD COLUMN rotated_to_session_id BIGINT UNSIGNED NULL
        COMMENT '轮换产生的新会话 ID；非空表示当前旧令牌已使用过一次' AFTER expires_at,
    ADD COLUMN revoke_reason VARCHAR(32) NULL
        COMMENT 'ROTATED 正常轮换 / REPLAY 重放 / LOGOUT 登出 / PASSWORD_CHANGED 改密' AFTER revoked_at;
