package com.css.workbench.vo;

import com.css.lesson.vo.LessonListItemVO;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 网格课次/顶部顺延清单复用的读取模型。
 * relatedDeferredLessonId：请假课次指向生成的待排，补课课次指向其待排来源；
 * makeup：本月产生的顺延已补所对应的补课课次，待排时为 null。
 */
public record AttendanceLessonVO(
        LessonListItemVO lesson,
        AttendanceReasonVO reason,
        Long relatedDeferredLessonId,
        LocalDate originalDate,
        AttendanceMakeupVO makeup,
        String actorName,
        LocalDateTime operatedAt,
        String action,
        String actionLabel) {
}
