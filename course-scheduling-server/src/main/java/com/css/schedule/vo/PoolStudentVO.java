package com.css.schedule.vo;

/**
 * 学生池条目（api-contract.md §8.1 students[]）。
 */
public record PoolStudentVO(Long id, String name, String gradeCode, String gradeLabel, Integer unitPrice) {
}
