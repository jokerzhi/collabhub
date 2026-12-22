package com.collabhub.identity.internal.security;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 邮箱验证令牌生成与哈希。
 *
 * <p>原始令牌包含 256 位加密安全随机数，Base64URL 编码适合放在链接中；
 * 数据库只保存 SHA-256 哈希，即使读库也无法直接取得可用链接。
 * 本类不决定有效期和消费状态，也不负责发送邮件。
 *
 * @date 2026-12-22 08:18
 */
@Component
public class EmailVerificationTokenFactory {

    private static final int TOKEN_BYTES = 32;

    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * 生成一对原始令牌和数据库哈希；原始令牌只能交给邮件投递链路。
     */
    public IssuedToken issue() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return new IssuedToken(rawToken, hash(rawToken));
    }

    /**
     * 计算令牌的 SHA-256 小写十六进制摘要，结果固定为 64 字符。
     */
    public String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("当前 JDK 不支持 SHA-256", ex);
        }
    }

    /**
     * 一次性生成结果；rawToken 不得写入数据库或日志。
     */
    public record IssuedToken(String rawToken, String tokenHash) {
    }
}
