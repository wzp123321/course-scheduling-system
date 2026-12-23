package com.css.agent.action.payload;

public record LessonCorrectPayload(Long lessonId, String targetStatus, Integer actualMinutes, String remark,
                                   LessonNoteDraft note) {
}
