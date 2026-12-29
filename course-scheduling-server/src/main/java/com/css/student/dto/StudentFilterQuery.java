package com.css.student.dto;

/**
 * 学生列表筛选（在既有姓名/年级/状态筛选上增加学科）。
 */
public record StudentFilterQuery(String keyword, String gradeCode, String status, Long subjectId,
                                 Integer page, Integer size) {

    public int pageNumber() {
        return page == null || page < 1 ? 1 : page;
    }

    public int pageSize() {
        int value = size == null ? 20 : size;
        return value < 1 ? 1 : Math.min(value, 100);
    }
}
