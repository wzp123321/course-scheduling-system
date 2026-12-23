package com.css.agent.action.payload;

public record LessonCompletePayload(Long lessonId, String remark, LessonNoteDraft note) {
}
