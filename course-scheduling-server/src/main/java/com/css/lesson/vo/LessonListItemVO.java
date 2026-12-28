package com.css.lesson.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 课次列表项（api-contract.md §1.6 LessonListItemVO，字段名与契约逐项对齐）。
 * 列表项不含 note 与 operationLogs（课后记录通过 hasNote 标识）。
 */
public record LessonListItemVO(
        Long id,
        Long studentId,
        String studentName,
        Long subjectId,
        String subjectName,
        Long courseId,
        LocalDate lessonDate,
        Long slotId,
        String slotName,
        LocalTime slotStart,
        LocalTime slotEnd,
        Integer plannedMinutes,
        Integer actualMinutes,
        Integer shortMinutes,
        String status,
        String statusLabel,
        boolean pausedPending,
        String originType,
        String originTypeLabel,
        @JsonProperty("isMakeup") boolean isMakeup,
        Long originLessonId,
        LocalDate originLessonDate,
        LocalDate deferredFromDate,
        Long billId,
        String billMonth,
        String deductionState,
        String deductionStateLabel,
        Integer deductionAmount,
        String remark,
        @JsonProperty("hasNote") boolean hasNote,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
