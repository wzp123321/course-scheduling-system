package com.css.agent.action.payload;

public record LessonNotePayload(Long lessonId, String content, String homework, String feedback) {
}
