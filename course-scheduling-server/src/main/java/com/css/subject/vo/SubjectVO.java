package com.css.subject.vo;

/**
 * 学科只读列表项（api-contract.md §4.1 SubjectVO）。
 *
 * @param id           学科 ID
 * @param name         学科名称
 * @param enabled      是否启用
 * @param sortOrder    排序值
 * @param studentCount 当前教师名下修读该学科且学生状态为在读/暂停的人数
 * @param priceMin     当前教师名下该学科在读/暂停学生单价最小值（分），无数据为 null
 * @param priceMax     当前教师名下该学科在读/暂停学生单价最大值（分），无数据为 null
 */
public record SubjectVO(
        Long id,
        String name,
        boolean enabled,
        int sortOrder,
        int studentCount,
        Integer priceMin,
        Integer priceMax) {
}
