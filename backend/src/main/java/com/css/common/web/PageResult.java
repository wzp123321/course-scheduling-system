package com.css.common.web;

import java.util.List;

/**
 * 统一分页响应体：{ list, total, page, size }。
 */
public record PageResult<T>(List<T> list, long total, int page, int size) {

    public static <T> PageResult<T> empty(int page, int size) {
        return new PageResult<>(List.of(), 0L, page, size);
    }

    public static <T> PageResult<T> of(List<T> list, long total, int page, int size) {
        return new PageResult<>(list == null ? List.of() : list, total, page, size);
    }
}
