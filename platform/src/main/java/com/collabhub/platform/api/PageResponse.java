package com.collabhub.platform.api;

import java.util.List;

import static java.util.Objects.requireNonNull;

/**
 * 所有分页列表共用的响应结构。
 *
 * <p>字段固定为 page、size、total、records；records 使用不可变副本且允许为空数组，
 * 不允许返回 null。各业务模块只负责提供当前页 DTO，不再发明外层分页字段。
 *
 * @date 2026-12-21 14:43
 */
public record PageResponse<T>(
        int page,
        int size,
        long total,
        List<T> records
) {
    public PageResponse {
        requireNonNull(records);
        records = List.copyOf(records);
    }
}
