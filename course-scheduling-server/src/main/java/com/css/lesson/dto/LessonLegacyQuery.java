package com.css.lesson.dto;

/**
 * 管理端历史遗留待上课列表查询参数：只按当前教师、待上课、未暂停待排、日期早于上月第一天过滤，
 * 支持学生、学科、学生姓名关键词与分页。
 */
public record LessonLegacyQuery(
        Long studentId,
        Long subjectId,
        String keyword,
        Integer page,
        Integer size) {
}
