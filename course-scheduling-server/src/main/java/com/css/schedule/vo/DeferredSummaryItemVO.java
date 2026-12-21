package com.css.schedule.vo;

import java.time.LocalDate;

/**
 * 顺延汇总条目（api-contract.md §8.2 deferredSummary.items[]）。
 */
public record DeferredSummaryItemVO(
        Long originLessonId,
        Long studentId,
        String studentName,
        Long subjectId,
        String subjectName,
        String sourceMonth,
        String outcome,
        String reason,
        String reasonLabel,
        Long newLessonId,
        LocalDate date,
        Long slotId) {
}
