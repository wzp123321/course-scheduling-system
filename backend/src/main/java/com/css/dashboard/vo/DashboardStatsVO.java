package com.css.dashboard.vo;

/**
 * 看板四项指标（api-contract.md §13.1），字段名与契约逐项对齐。
 *
 * @param month                 回显入参月份 YYYY-MM
 * @param scheduledLessonCount  本月排课节数（活记录）
 * @param completedLessonCount  本月已完成节数（含部分上课）
 * @param actualIncome          本月实际收入（分）
 * @param activeStudentCount    在读学生数（与 month 无关）
 */
public record DashboardStatsVO(
        String month,
        int scheduledLessonCount,
        int completedLessonCount,
        int actualIncome,
        int activeStudentCount) {
}
