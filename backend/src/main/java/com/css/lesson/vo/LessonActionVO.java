package com.css.lesson.vo;

/**
 * 课次操作响应（api-contract.md §1.6 LessonActionVO）。
 * <ul>
 *   <li>完成/部分上课：deferredLessonId=null、cancelledDeferredLessonId=null；</li>
 *   <li>请假/纠错改判请假：deferredLessonId = 新生成的顺延待排记录 ID；</li>
 *   <li>纠错改判已完成/部分上课：cancelledDeferredLessonId = 被撤销的顺延待排记录 ID。</li>
 * </ul>
 */
public record LessonActionVO(
        LessonDetailVO lesson,
        Long deferredLessonId,
        Long cancelledDeferredLessonId) {
}
