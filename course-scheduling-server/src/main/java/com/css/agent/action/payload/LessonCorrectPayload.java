package com.css.agent.action.payload;

public record LessonCorrectPayload(Long lessonId, String targetStatus, Integer actualMinutes, String remark,
                                   LessonNoteDraft note, String reasonType, String reasonDetail) {

    public LessonCorrectPayload(Long lessonId, String targetStatus, Integer actualMinutes, String remark,
                                LessonNoteDraft note) {
        this(lessonId, targetStatus, actualMinutes, remark, note, null, null);
    }
}
