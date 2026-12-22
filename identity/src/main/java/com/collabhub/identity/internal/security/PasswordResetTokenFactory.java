package com.collabhub.identity.internal.security;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 密码重置令牌生成与哈希。256 位随机数使 SHA-256 足够，无需使用面向弱口令的慢哈希。
 * 本类不决定 30 分钟有效期、不写库，也不发送邮件。
 *
 * @date 2026-12-22 13:23
 */
@Component
public class PasswordResetTokenFactory {

    private static final int TOKEN_BYTES = 32;
    private final SecureRandom secureRandom = new SecureRandom();

    public IssuedToken issue() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return new IssuedToken(raw, hash(raw));
    }

    /** 原始令牌只交给邮件链路；数据库存储和查询使用 64 字符小写哈希。 */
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
