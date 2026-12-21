package com.css.schedule.vo;

import java.time.LocalDateTime;

/**
 * 顺延待补区卡片（api-contract.md §8.1 deferred[]）。
 */
public record DeferredCardVO(
        Long originLessonId,
        Long studentId,
        String studentName,
        Long subjectId,
        String subjectName,
        String sourceMonth,
        Integer plannedMinutes,
        String slotName,
        LocalDateTime createdAt) {
}
