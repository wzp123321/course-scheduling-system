package com.css.student.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 学生详情（api-contract.md §5.4 StudentDetailVO）：档案 + 分学科收费标准 + 当前教师名下课程 + 活课次汇总。
 * 学生维度操作记录不内嵌在此，由 GET /api/students/{id}/operation-logs（common.log）单独分页查询。
 */
public record StudentDetailVO(
        Long id,
        String name,
        String gender,
        String genderLabel,
        String gradeCode,
        String gradeLabel,
        String status,
        String statusLabel,
        String parentName,
        String parentPhone,
        String school,
        String address,
        String provinceCode,
        String provinceName,
        String cityCode,
        String cityName,
        String districtCode,
        String districtName,
        String remark,
        List<StudentPriceVO> prices,
        List<CourseVO> courses,
        StudentSummaryVO summary,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
