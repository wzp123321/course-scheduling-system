package com.css.workbench.vo;

import com.css.student.vo.StudentPriceVO;

import java.time.LocalDate;
import java.util.List;

/**
 * 工作台学生精简目录项（GET /api/workbench/students）：
 * 保留学生状态与分学科收费标准，并附带当前教师名下最近一次已上课次信息（可为空）。
 */
public record WorkbenchStudentVO(
        Long id,
        String name,
        String status,
        String statusLabel,
        List<StudentPriceVO> prices,
        LocalDate lastLessonDate,
        String lastLessonStatus,
        String lastLessonStatusLabel) {
}
