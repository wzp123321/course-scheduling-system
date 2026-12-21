package com.css.lesson.vo;

import java.time.LocalDateTime;

/**
 * 课后记录（api-contract.md §1.6 LessonNoteVO）。
 */
public record LessonNoteVO(
        Long lessonId,
        String content,
        String homework,
        String feedback,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
