package com.css.workbench.vo;

import java.time.LocalDate;
import java.util.List;

/** 工作台「上课情况」聚合响应：一个请求给出整月网格、原因、顺延清单与口径汇总。 */
public record AttendanceMonthVO(
        String month,
        LocalDate today,
        List<AttendanceSlotVO> slots,
        List<AttendanceLessonVO> lessons,
        AttendanceDeferralsVO deferrals,
        AttendanceSummaryVO summary) {
}
