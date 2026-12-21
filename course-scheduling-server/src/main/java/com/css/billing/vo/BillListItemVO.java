package com.css.billing.vo;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 收费单列表项（api-contract.md §1.6 BillListItemVO）：列表内已含 items/deductions，便于展开行直接展示。
 */
public record BillListItemVO(
        Long id,
        String month,
        Long studentId,
        String studentName,
        Integer totalAmount,
        String status,
        String statusLabel,
        LocalDate paidDate,
        String remark,
        List<BillItemVO> items,
        Integer deductionTotal,
        List<BillDeductionVO> deductions,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
