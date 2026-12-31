package com.css.dashboard.vo;

import java.util.List;

/**
 * 近 6 个月趋势响应（design-detail §1.1）。
 *
 * @param months 固定 6 条，按末月往前升序排列
 */
public record DashboardTrendVO(List<DashboardTrendMonthVO> months) {
}
