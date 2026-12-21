package com.css.workbench.vo;

import com.css.billing.vo.RefundPendingVO;

import java.util.List;

/**
 * 工作台概览（api-contract.md §14.1）：顶部指标 + 今日课表 + 待办。
 */
public record WorkbenchOverviewVO(
        String date,
        String month,
        WorkbenchStatsVO stats,
        List<WorkbenchLessonVO> todayLessons,
        List<RefundPendingVO> todos) {
}
