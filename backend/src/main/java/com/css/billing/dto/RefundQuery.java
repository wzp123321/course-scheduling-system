package com.css.billing.dto;

/**
 * 退费单列表查询参数（api-contract.md §10.1）。
 */
public record RefundQuery(String status, Long studentId, int page, int size) {

    public static RefundQuery of(String status, Long studentId, Integer page, Integer size) {
        return new RefundQuery(status, studentId, page == null ? 1 : page, size == null ? 20 : size);
    }
}
