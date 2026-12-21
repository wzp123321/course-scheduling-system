package com.css.schedule.vo;

/**
 * 保存成功的变更（api-contract.md §8.2 saved[]）。
 */
public record SavedChangeVO(
        String clientId,
        String type,
        Long lessonId,
        Long newLessonId,
        Long originLessonId) {
}
