package com.css.student.vo;

/**
 * 学生分学科收费标准（api-contract.md §1.6 / §5.1）。
 *
 * @param subjectId   学科 ID
 * @param subjectName 学科名称
 * @param unitPrice   单价（分/节）
 */
public record StudentPriceVO(Long subjectId, String subjectName, Integer unitPrice) {
}
