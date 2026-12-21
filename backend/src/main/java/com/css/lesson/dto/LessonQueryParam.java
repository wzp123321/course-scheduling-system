package com.css.lesson.dto;

/**
 * 课次列表查询参数（api-contract.md §7.1，由 Controller 从 Query 参数组装后交给 Service 解析校验）。
 *
 * @param month       月份 YYYY-MM（lessonDate 在该月；顺延待排 lessonDate=null 不命中）
 * @param startDate   开始日期 YYYY-MM-DD（含）
 * @param endDate     结束日期 YYYY-MM-DD（含）
 * @param studentId   学生 ID
 * @param keyword     学生姓名模糊
 * @param subjectId   学科 ID（经 course）
 * @param status      课次状态 code，支持派生码 PAUSED_PENDING
 * @param includeDead 是否包含死记录，默认 false
 * @param page        页码，默认 1
 * @param size        每页条数，默认 20
 */
public record LessonQueryParam(
        String month,
        String startDate,
        String endDate,
        Long studentId,
        String keyword,
        Long subjectId,
        String status,
        Boolean includeDead,
        Integer page,
        Integer size) {

    public static LessonQueryParam empty() {
        return new LessonQueryParam(null, null, null, null, null, null, null, null, null, null);
    }
}
