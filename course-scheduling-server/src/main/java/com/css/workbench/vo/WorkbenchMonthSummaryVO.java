package com.css.workbench.vo;

import java.util.List;

/**
 * 工作台月度小结（GET /api/workbench/month-summary）：
 * 已上/已排按 lesson_date 归属所选自然月，实收按 paid_date 归属所选自然月；
 * trend 固定近 6 个月（含所选月），月份升序。
 */
public record WorkbenchMonthSummaryVO(
        String month,
        int taughtCount,
        int scheduledCount,
        int partialCount,
        long receivedAmount,
        int receivedCount,
        List<TrendVO> trend) {

    /** 趋势项：已上课时数与实收金额（分）。 */
    public record TrendVO(String month, int taughtCount, long receivedAmount) {
    }
}
