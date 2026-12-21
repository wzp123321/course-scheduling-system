package com.css.billing.dto;

/**
 * 收费单列表查询参数（api-contract.md §9.1）。
 *
 * @param month     YYYY-MM 收费月份（可选）
 * @param studentId 学生 ID（可选）
 * @param status    billStatus code（可选：UNPAID / PAID / CANCELLED）
 * @param keyword   学生姓名模糊（可选）
 * @param page      页码，默认 1
 * @param size      每页条数，默认 20
 */
public record BillQuery(String month, Long studentId, String status, String keyword, int page, int size) {

    public static BillQuery of(String month, Long studentId, String status, String keyword, Integer page, Integer size) {
        return new BillQuery(month, studentId, status, keyword,
                page == null ? 1 : page, size == null ? 20 : size);
    }
}
