package com.css.student.vo;

/**
 * 学生详情实时汇总（api-contract.md §5.4 summary，不落表，仅统计当前教师名下该学生的活课次）。
 *
 * @param taughtCount          活课次中 COMPLETED + PARTIAL 数量
 * @param completedCount       COMPLETED 数量
 * @param partialCount         PARTIAL 数量
 * @param pendingCount         PENDING 数量（含 pausedPending 暂停待排）
 * @param pausedPendingCount   PENDING 且 pausedPending=true 数量
 * @param deferredPendingCount DEFERRED_PENDING 数量
 * @param liveLessonCount      活课次总数（PENDING/COMPLETED/PARTIAL/DEFERRED_PENDING）
 */
public record StudentSummaryVO(
        int taughtCount,
        int completedCount,
        int partialCount,
        int pendingCount,
        int pausedPendingCount,
        int deferredPendingCount,
        int liveLessonCount) {
}
