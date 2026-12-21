package com.css.billing.vo;

/**
 * 退费单明细行（api-contract.md §1.6 RefundItemVO）。
 */
public record RefundItemVO(
        Long id,
        Long subjectId,
        String subjectName,
        Integer lessonCount,
        Integer unitPrice,
        Integer subtotal) {
}
