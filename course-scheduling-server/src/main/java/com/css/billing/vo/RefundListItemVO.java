package com.css.billing.vo;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 退费单列表项（api-contract.md §1.6 RefundListItemVO）。
 */
public record RefundListItemVO(
        Long id,
        Long studentId,
        String studentName,
        Long billId,
        String billMonth,
        Integer totalAmount,
        String status,
        String statusLabel,
        LocalDate refundDate,
        String remark,
        List<RefundItemVO> items,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
