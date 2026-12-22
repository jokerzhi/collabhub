package com.collabhub.platform.identity;

import java.util.Optional;

/**
 * 其他业务模块查询身份状态的端口。
 *
 * <p>只暴露邮箱验证结果和用户 ID，避免 workspace 访问 identity 的实体、状态枚举或 Repository。
 * 本端口不处理登录、授权和邀请流程。
 *
 * @date 2026-12-22 08:18
 */
public interface IdentityPort {

    /**
     * 判断用户是否已完成邮箱验证且账号正常。
     *
     * @param userId 用户主键
     * @return 仅未删除、ACTIVE 且验证时间非空时返回 true
     */
    boolean isVerified(long userId);

    /**
     * 按邮箱查找可接受协作邀请的已验证用户。
     *
     * @param email 邮箱，大小写和首尾空格不影响查询
     * @return 已验证用户 ID；未知、未验证或已删除账号返回 empty
     */
    Optional<Long> findVerifiedUserId(String email);
}
