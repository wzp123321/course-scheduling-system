package com.css.billing.vo;

import com.css.common.enums.BillGenerateAction;

/**
 * 出账结果条目（api-contract.md §8.2 保存响应 bills[] 形状，供 schedule 泳道复用）。
 */
public record BillGenerateEntryVO(
        Long billId,
        Long studentId,
        String studentName,
        String month,
        String action,
        String actionLabel,
        Integer totalAmount,
        String status) {

    /** 由出账动作枚举组装（action/actionLabel 与枚举 code/label 一致）。 */
    public static BillGenerateEntryVO of(Long billId, Long studentId, String studentName, String month,
                                         BillGenerateAction action, Integer totalAmount, String status) {
        return new BillGenerateEntryVO(billId, studentId, studentName, month,
                action.getCode(), action.getLabel(), totalAmount, status);
    }
}
