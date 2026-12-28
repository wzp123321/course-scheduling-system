package com.css.workbench.vo;

import java.time.LocalDate;
import java.time.LocalTime;

public record AttendanceMakeupVO(
        Long lessonId,
        LocalDate lessonDate,
        String slotName,
        LocalTime slotStart,
        LocalTime slotEnd,
        String status) {
}
