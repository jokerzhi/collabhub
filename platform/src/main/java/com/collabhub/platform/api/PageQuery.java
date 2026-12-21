package com.collabhub.platform.api;

import com.collabhub.platform.error.BusinessException;
import org.springframework.http.HttpStatus;

/**
 * 所有分页接口共用的页码与每页数量。
 *
 * <p>页码从 1 开始，size 最大 100。校验集中在 platform，避免不同模块分别发明
 * 0 起始页、无限 size 或不同错误码。该对象只承载分页语义，不依赖 MyBatis。
 *
 * @date 2026-12-21 14:43
 */
public record PageQuery(int page, int size) {

    public static final int DEFAULT_PAGE = 1;
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    public PageQuery {
        if (page < 1) {
            throw invalid("page 必须是大于等于 1 的整数");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw invalid("size 必须是 1 到 " + MAX_SIZE + " 之间的整数");
        }
    }

    /**
     * 解析 HTTP 查询参数；null 或空白使用统一默认值。
     *
     * @throws BusinessException 非数字或超出边界时返回 400 VALIDATION_FAILED
     */
    public static PageQuery parse(String rawPage, String rawSize) {
        try {
            return new PageQuery(parseNumber(rawPage, DEFAULT_PAGE), parseNumber(rawSize, DEFAULT_SIZE));
        } catch (NumberFormatException ex) {
            throw invalid("page 和 size 必须是有效整数");
        }
    }

    private static int parseNumber(String value, int defaultValue) {
        return value == null || value.isBlank() ? defaultValue : Integer.parseInt(value.trim());
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message);
    }
}
