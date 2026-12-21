package com.css.student.vo;

/**
 * 退课结算生成的退费单摘要（api-contract.md §5.6 settlement.refunds[]）。
 */
public record RefundBriefVO(
        Long refundId,
        Long billId,
        String billMonth,
        Integer totalAmount) {
}
