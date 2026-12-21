package com.css.schedule.vo;

import java.time.LocalTime;

/**
 * 网格格内课次（api-contract.md §8.1 GridLessonVO）。
 */
public record GridLessonVO(
        Long id,
        Long studentId,
        String studentName,
        Long subjectId,
        String subjectName,
        String status,
        String statusLabel,
        boolean pausedPending,
        String originType,
        boolean isMakeup,
        Long billId,
        LocalTime slotStart,
        LocalTime slotEnd) {
}
