package com.css.billing.dto;

/**
 * 未挂账退款列表查询参数（api-contract.md §11.1）。
 * 不传 status 返回全部；待处理记录跨月仍返回（无月份过滤）。
 */
public record RefundPendingQuery(String status, Long studentId, int page, int size) {

    public static RefundPendingQuery of(String status, Long studentId, Integer page, Integer size) {
        return new RefundPendingQuery(status, studentId, page == null ? 1 : page, size == null ? 20 : size);
    }
}
