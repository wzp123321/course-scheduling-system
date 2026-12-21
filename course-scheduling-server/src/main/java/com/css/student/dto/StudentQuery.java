package com.css.student.dto;

/**
 * 学生列表查询参数（api-contract.md §5.1）。
 *
 * @param keyword 姓名模糊搜索（可选）
 * @param grade   年级精确匹配（可选）
 * @param status  studentStatus code（可选：ACTIVE / PAUSED / CLOSED / WITHDRAWN）
 * @param page    页码，默认 1，≥1
 * @param size    每页条数，默认 20，1–100
 */
public record StudentQuery(String keyword, String grade, String status, int page, int size) {

    /** page/size 为空时取默认值 1 / 20。 */
    public static StudentQuery of(String keyword, String grade, String status, Integer page, Integer size) {
        return new StudentQuery(keyword, grade, status,
                page == null ? 1 : page,
                size == null ? 20 : size);
    }
}
