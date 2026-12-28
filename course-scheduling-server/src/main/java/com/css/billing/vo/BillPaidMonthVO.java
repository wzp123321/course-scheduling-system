package com.css.billing.vo;

import java.util.List;

/**
 * 按收款日期查询的月度已收收费单（GET /api/bills/paid-month）。
 *
 * @param month       收款日期所在自然月 YYYY-MM
 * @param total       当前教师在收款月内已收的收费单总数
 * @param totalAmount 全部匹配收费单金额合计（分），不受当前页影响
 * @param page        页码
 * @param size        每页条数
 * @param bills       当前页收费单列表项
 */
public record BillPaidMonthVO(
        String month,
        long total,
        long totalAmount,
        int page,
        int size,
        List<BillListItemVO> bills) {
}
