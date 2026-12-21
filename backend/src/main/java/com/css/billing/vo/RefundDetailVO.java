package com.css.billing.vo;

import com.css.common.log.vo.OperationLogVO;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 退费单详情（api-contract.md §1.6）= RefundListItemVO 全部字段 + operationLogs（REFUND 对象维度倒序）。
 */
public record RefundDetailVO(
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
        LocalDateTime updatedAt,
        List<OperationLogVO> operationLogs) {

    /** 由列表项 + 操作记录组装详情。 */
    public static RefundDetailVO of(RefundListItemVO item, List<OperationLogVO> operationLogs) {
        return new RefundDetailVO(
                item.id(), item.studentId(), item.studentName(), item.billId(), item.billMonth(),
                item.totalAmount(), item.status(), item.statusLabel(), item.refundDate(), item.remark(),
                item.items(), item.createdAt(), item.updatedAt(),
                operationLogs == null ? List.of() : operationLogs);
    }
}
