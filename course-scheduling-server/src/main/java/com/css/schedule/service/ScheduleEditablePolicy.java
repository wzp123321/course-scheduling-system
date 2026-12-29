package com.css.schedule.service;

import com.css.schedule.config.ScheduleProperties;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.YearMonth;

/**
 * 排课可编辑范围唯一判定：网格展示、保存校验与源课次判断共用同一口径。
 */
@Component
public class ScheduleEditablePolicy {

    /** 某个月内可编辑的连续日期区间（闭区间）。 */
    public record EditableRange(LocalDate from, LocalDate to) {
    }

    private final ScheduleProperties properties;

    public ScheduleEditablePolicy(ScheduleProperties properties) {
        this.properties = properties;
    }

    /** 当前配置下整体可编辑日期范围。 */
    public EditableRange overallRange(LocalDate today) {
        YearMonth cur = YearMonth.from(today);
        YearMonth firstMonth = cur.minusMonths(properties.getEditableMonthsBefore());
        YearMonth lastMonth = cur.plusMonths(properties.getEditableMonthsAhead());
        LocalDate from = firstMonth.atDay(1);
        if (firstMonth.equals(cur) && !properties.isAllowPastDatesInCurrentMonth()) {
            from = today;
        }
        return new EditableRange(from, lastMonth.atEndOfMonth());
    }

    /** 指定月份的可编辑区间；月份超出可编辑范围时返回 null。 */
    public EditableRange monthRange(YearMonth month, LocalDate today) {
        if (month == null || today == null) {
            return null;
        }
        EditableRange overall = overallRange(today);
        YearMonth firstMonth = YearMonth.from(overall.from());
        YearMonth lastMonth = YearMonth.from(overall.to());
        if (month.isBefore(firstMonth) || month.isAfter(lastMonth)) {
            return null;
        }
        LocalDate from = month.atDay(1).isBefore(overall.from()) ? overall.from() : month.atDay(1);
        LocalDate to = month.atEndOfMonth().isAfter(overall.to()) ? overall.to() : month.atEndOfMonth();
        if (month.equals(YearMonth.from(today)) && !properties.isAllowPastDatesInCurrentMonth()
                && from.isBefore(today)) {
            from = today;
        }
        if (from.isAfter(to)) {
            return null;
        }
        return new EditableRange(from, to);
    }

    public boolean isMonthEditable(YearMonth month, LocalDate today) {
        return monthRange(month, today) != null;
    }

    public boolean isDateEditable(YearMonth month, LocalDate date, LocalDate today) {
        if (month == null || date == null || today == null || !YearMonth.from(date).equals(month)) {
            return false;
        }
        EditableRange range = monthRange(month, today);
        return range != null && !date.isBefore(range.from()) && !date.isAfter(range.to());
    }
}
