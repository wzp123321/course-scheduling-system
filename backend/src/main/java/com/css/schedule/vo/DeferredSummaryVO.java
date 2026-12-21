package com.css.schedule.vo;

import java.util.List;

/**
 * 顺延待补汇总（api-contract.md §8.2 deferredSummary）。
 * totalCount=保存前顺延待排数；placedCount=本次成功补课数；leftCount=保存后仍待排数。
 */
public record DeferredSummaryVO(
        int totalCount,
        int placedCount,
        int leftCount,
        List<DeferredSummaryItemVO> items) {
}
