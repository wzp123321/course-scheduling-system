package com.css.agent.action.payload;

public record LessonLeavePayload(Long lessonId, String remark, String reasonType, String reasonDetail) {

    /** 兼容旧构造：该调用没有结构化原因，预览会拒绝，必须补传 reasonType/reasonDetail。 */
    public LessonLeavePayload(Long lessonId, String remark) {
        this(lessonId, remark, null, null);
    }
}
