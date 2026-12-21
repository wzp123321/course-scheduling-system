package com.css.billing.vo;

/**
 * 收费单明细行（api-contract.md §1.6 BillItemVO）。
 */
public record BillItemVO(
        Long id,
        Long subjectId,
        String subjectName,
        String itemType,
        String itemTypeLabel,
        String sourceMonth,
        Integer lessonCount,
        Integer unitPrice,
        Integer subtotal) {
}
