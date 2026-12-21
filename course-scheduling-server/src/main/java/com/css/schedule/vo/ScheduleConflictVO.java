package com.css.schedule.vo;

import java.time.LocalDate;

/**
 * 保存冲突项（api-contract.md §8.2 conflicts[]）。
 */
public record ScheduleConflictVO(
        String clientId,
        String type,
        Long lessonId,
        Long originLessonId,
        LocalDate date,
        Long slotId,
        Long studentId,
        String reason,
        String reasonLabel,
        ConflictOccupantVO occupant) {
}
