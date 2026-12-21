package com.css.student.mapper;

import lombok.Data;

/**
 * 学生详情汇总统计行（student 包自定义查询结果，不落表）。
 * 口径：仅统计当前教师名下该学生的活课次（PENDING / COMPLETED / PARTIAL / DEFERRED_PENDING）。
 */
@Data
public class StudentSummaryRow {

    /** 活课次中 COMPLETED + PARTIAL 数量。 */
    private Long taughtCount;
    /** COMPLETED 数量。 */
    private Long completedCount;
    /** PARTIAL 数量。 */
    private Long partialCount;
    /** PENDING 数量（含暂停待排）。 */
    private Long pendingCount;
    /** PENDING 且 paused_pending=1 数量。 */
    private Long pausedPendingCount;
    /** DEFERRED_PENDING 数量。 */
    private Long deferredPendingCount;
    /** 活课次总数。 */
    private Long liveLessonCount;
}
