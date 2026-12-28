package com.css.workbench.vo;

import java.util.List;

public record AttendanceDeferralsVO(
        List<AttendanceLessonVO> items,
        int currentPendingCount,
        int currentScheduledCount,
        int historyPendingCount,
        List<AttendancePendingMonthVO> historyPendingMonths) {
}
