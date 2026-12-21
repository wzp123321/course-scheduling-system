package com.css.schedule.vo;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 冲突占用课次信息（api-contract.md §8.2 conflicts[].occupant / §3.6 CellOccupant）。
 */
public record ConflictOccupantVO(
        Long studentId,
        String studentName,
        Long lessonId,
        LocalDate lessonDate,
        Long slotId,
        String slotName,
        LocalTime slotStart,
        LocalTime slotEnd) {
}
