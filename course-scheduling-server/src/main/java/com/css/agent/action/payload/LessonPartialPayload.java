package com.css.agent.action.payload;

public record LessonPartialPayload(Long lessonId, Integer actualMinutes, String remark, LessonNoteDraft note) {
}
