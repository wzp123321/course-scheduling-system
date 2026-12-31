package com.css.dashboard.vo;

/**
 * 趋势聚合 SQL 单行结果（design-detail §1.1）。
 *
 * @param month            月份 YYYY-MM
 * @param scheduledLessons 排课节数
 * @param completedLessons 已完成节数
 * @param actualIncome     实际收入（分）
 */
public record DashboardTrendAggregateRow(
        String month,
        long scheduledLessons,
        long completedLessons,
        long actualIncome) {
}
