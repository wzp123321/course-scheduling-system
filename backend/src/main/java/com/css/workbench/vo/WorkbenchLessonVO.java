package com.css.workbench.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 工作台课次项（api-contract.md §14 WorkbenchLessonVO）。
 */
public record WorkbenchLessonVO(
        Long lessonId,
        Long studentId,
        String studentName,
        Long subjectId,
        String subjectName,
        LocalDate lessonDate,
        String slotName,
        LocalTime slotStart,
        LocalTime slotEnd,
        Integer plannedMinutes,
        Integer actualMinutes,
        Integer shortMinutes,
        String status,
        String statusLabel,
        boolean pausedPending,
        @JsonProperty("isMakeup") boolean isMakeup,
        Long billId,
        boolean operable) {
}
