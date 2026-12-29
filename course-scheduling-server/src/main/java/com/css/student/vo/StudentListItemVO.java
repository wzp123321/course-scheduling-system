package com.css.student.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 学生列表项（api-contract.md §5.1 StudentListItemVO）。
 */
public record StudentListItemVO(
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
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
