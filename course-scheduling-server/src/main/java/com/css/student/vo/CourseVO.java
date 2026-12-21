package com.css.student.vo;

/**
 * 学生课程（api-contract.md §5.4 StudentDetailVO.courses[]）。
 *
 * @param id          课程 ID
 * @param subjectId   学科 ID
 * @param subjectName 学科名称
 * @param status      courseStatus code（ACTIVE / CLOSED）
 * @param statusLabel 课程状态中文
 * @param round       课程轮次（建档为 1，每次复课 +1）
 * @param createdAt   创建时间
 */
public record CourseVO(
        Long id,
        Long subjectId,
        String subjectName,
        String status,
        String statusLabel,
        Integer round,
        java.time.LocalDateTime createdAt) {
}
