package com.collabhub.workspace.internal.domain;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 工作空间 URL 标识的生成规则。
 *
 * <p>名称只用于生成可读前缀，唯一性由 12 位随机十六进制后缀和数据库唯一索引共同保证。
 * 中文等非 ASCII 名称会退化为 {@code workspace} 前缀，避免生成空 slug 或把中文编码
 * 细节带进未来路由。后缀由调用方每次重新生成，不能根据名称推导已有空间。
 *
 * @date 2026-12-18 15:23
 */
public final class WorkspaceSlug {

    private static final Pattern NON_SLUG_CHARACTERS = Pattern.compile("[^a-z0-9]+");
    private static final Pattern EDGE_DASHES = Pattern.compile("(^-+|-+$)");

    private WorkspaceSlug() {
    }

    /**
     * 根据空间名称生成带随机后缀的 slug。
     *
     * @param name 已确认符合长度规则的空间名称
     * @return 最长 77 字符的小写 slug；调用方仍需通过唯一索引处理理论上的随机碰撞
     */
    public static String generate(String name) {
        String base = NON_SLUG_CHARACTERS.matcher(name.trim().toLowerCase(Locale.ROOT)).replaceAll("-");
        base = EDGE_DASHES.matcher(base).replaceAll("");
        if (base.isEmpty()) {
            base = "workspace";
        }

        String randomSuffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return base + "-" + randomSuffix;
    }
}
