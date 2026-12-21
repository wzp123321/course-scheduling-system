package com.css.schedule.vo;

import java.time.LocalDate;
import java.util.List;

/**
 * 网格某一天（api-contract.md §8.1 days[]）。
 */
public record ScheduleDayVO(
        LocalDate date,
        int day,
        int weekday,
        String weekdayLabel,
        boolean editable,
        List<ScheduleCellVO> cells) {
}
