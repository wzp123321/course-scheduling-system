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
        boolean operable,
        /** 折价单价快照 P（分）：部分上课折价实时预览用；取不到时为 null（退回提交后由服务端计算）。 */
        Integer unitPrice) {
}
