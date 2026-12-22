package com.collabhub.workspace.internal.security;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 空间邀请令牌生成与哈希。使用 256 位随机数，数据库只存 SHA-256；
 * 与身份模块分开实现，避免 workspace 依赖 identity 的内部安全组件。
 *
 * @date 2026-12-22 11:15
 */
@Component
public class WorkspaceInvitationTokenFactory {

    private static final int TOKEN_BYTES = 32;
    private final SecureRandom secureRandom = new SecureRandom();

    public IssuedToken issue() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return new IssuedToken(rawToken, hash(rawToken));
    }

    /** 原始令牌不得写入数据库或日志；哈希结果固定为 64 个小写十六进制字符。 */
    public static String hash(String rawToken) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("当前 JDK 不支持 SHA-256", ex);
        }
    }

    public record IssuedToken(String rawToken, String tokenHash) {
    }
}
