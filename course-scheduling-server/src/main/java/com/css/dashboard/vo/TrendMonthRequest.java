package com.css.dashboard.vo;

import jakarta.validation.constraints.NotNull;

/**
 * 近 6 个月趋势查询请求体（design-detail §1.1）。
 *
 * @param endMonth 末月 YYYY-MM，必填；格式非法由 MonthUtil 抛 40002
 */
public record TrendMonthRequest(@NotNull(message = "endMonth 不能为空") String endMonth) {
}
