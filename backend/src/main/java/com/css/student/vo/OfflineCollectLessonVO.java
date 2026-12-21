package com.css.student.vo;

import java.time.LocalDate;

/**
 * 退课结算中 bill_id 为空的已上课次（api-contract.md §5.6 settlement.offlineCollectLessons[]）：
 * 提示教师按当前单价线下向家长收取，不进系统账务。
 */
public record OfflineCollectLessonVO(
        Long lessonId,
        LocalDate lessonDate,
        Long subjectId,
        String subjectName,
        Integer unitPrice) {
}
