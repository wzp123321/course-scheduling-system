package com.css.dashboard.vo;

/**
 * 趋势单月数据（design-detail §1.1）。
 *
 * @param month            月份 YYYY-MM
 * @param scheduledLessons 排课节数（活记录）
 * @param completedLessons 已完成节数（含部分上课）
 * @param actualIncome     当月实际收入（分）
 */
public record DashboardTrendMonthVO(
        String month,
        int scheduledLessons,
        int completedLessons,
        int actualIncome) {
}
