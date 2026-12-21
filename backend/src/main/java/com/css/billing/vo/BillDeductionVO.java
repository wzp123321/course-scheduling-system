package com.css.billing.vo;

import java.time.LocalDate;

/**
 * 收费单少上折价扣减明细（api-contract.md §1.6 BillDeductionVO）。
 */
public record BillDeductionVO(
        Long id,
        Long lessonId,
        Long subjectId,
        String subjectName,
        String sourceMonth,
        LocalDate sourceLessonDate,
        Integer shortMinutes,
        Integer plannedMinutes,
        Integer deductionAmount) {
}
