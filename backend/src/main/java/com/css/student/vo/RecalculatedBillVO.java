package com.css.student.vo;

import com.css.billing.vo.BillItemVO;

import java.util.List;

/**
 * 退课结算重算后的未收收费单摘要（api-contract.md §5.6 settlement.recalculatedBills[]）。
 * items 为重算后的明细行（直接复用契约公共对象 BillItemVO）。
 */
public record RecalculatedBillVO(
        Long billId,
        String month,
        Integer oldTotalAmount,
        Integer newTotalAmount,
        List<BillItemVO> items) {
}
