package com.css.workbench.vo;

/**
 * 工作台顶部三项指标（api-contract.md §14.1；另含上月漏点数 missedCount）。
 * 按契约只展示今日相关三项，不展示月度汇总。
 */
public record WorkbenchStatsVO(
        int todayLessonCount,
        int monthPendingCount,
        int todoCount,
        int missedCount,
        int legacyPendingCount,
        int deferredPendingCount,
        int pausedStudentCount) {
}
