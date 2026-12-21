package com.css.billing.vo;

import com.css.common.log.vo.OperationLogVO;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 收费单详情（api-contract.md §1.6）= BillListItemVO 全部字段 + operationLogs（BILL 对象维度倒序）。
 */
public record BillDetailVO(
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
        LocalDateTime updatedAt,
        List<OperationLogVO> operationLogs) {

    /** 由列表项 + 操作记录组装详情（字段逐项平铺，与契约一致）。 */
    public static BillDetailVO of(BillListItemVO item, List<OperationLogVO> operationLogs) {
        return new BillDetailVO(
                item.id(), item.month(), item.studentId(), item.studentName(), item.totalAmount(),
                item.status(), item.statusLabel(), item.paidDate(), item.remark(),
                item.items(), item.deductionTotal(), item.deductions(), item.createdAt(), item.updatedAt(),
                operationLogs == null ? List.of() : operationLogs);
    }
}
