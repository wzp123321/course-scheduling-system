package com.css.schedule.vo;

/**
 * 网格单元格：slotId + 格内课次（无课次为 null）。
 */
public record ScheduleCellVO(Long slotId, GridLessonVO lesson) {
}
