package com.css.billing.vo;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 未挂账退款待办项（api-contract.md §1.6 RefundPendingVO）。
 */
public record RefundPendingVO(
        Long id,
        Long studentId,
        String studentName,
        Long sourceLessonId,
        String sourceMonth,
        LocalDate sourceLessonDate,
        Long subjectId,
        String subjectName,
        Integer shortMinutes,
        Integer plannedMinutes,
        Integer amount,
        String status,
        String statusLabel,
        LocalDateTime processedAt,
        String remark,
        LocalDateTime createdAt) {
}
