package com.css.workbench.vo;

public record AttendanceSummaryVO(
        int completedCount,
        int partialCount,
        int leaveCount,
        int pausedPendingCount,
        int waitingCount,
        int attendedCount,
        int notAttendedCount,
        int actualMinutes,
        int shortMinutes,
        int makeupAttendedCount) {

    public static AttendanceSummaryVO empty() {
        return new AttendanceSummaryVO(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }
}
