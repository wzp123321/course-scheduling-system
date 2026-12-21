package com.css.student.vo;

import java.util.List;

/**
 * 退课整退结算结果（api-contract.md §5.6 settlement）：逐张收费单的退费/取消/重算 +
 * 未计费课次线下收取提示 + 活记录作废数 + 折价转未挂账退款 ID。
 */
public record WithdrawSettlementVO(
        List<RefundBriefVO> refunds,
        List<Long> cancelledBillIds,
        List<RecalculatedBillVO> recalculatedBills,
        Integer voidedLessonCount,
        List<OfflineCollectLessonVO> offlineCollectLessons,
        List<Long> refundPendingIds) {

    /** 全空结算（无收费单、无课次），列表字段均为空列表。 */
    public static WithdrawSettlementVO empty() {
        return new WithdrawSettlementVO(List.of(), List.of(), List.of(), 0, List.of(), List.of());
    }
}
