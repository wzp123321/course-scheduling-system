package com.css.schedule.vo;

import com.css.billing.vo.BillGenerateEntryVO;

import java.util.List;

/**
 * 批量保存排课响应（api-contract.md §8.2 响应 data）。
 */
public record ScheduleSaveResultVO(
        List<SavedChangeVO> saved,
        List<ScheduleConflictVO> conflicts,
        List<BillGenerateEntryVO> bills,
        DeferredSummaryVO deferredSummary) {
}
