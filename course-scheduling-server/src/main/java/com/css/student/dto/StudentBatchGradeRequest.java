package com.css.student.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 批量升年级请求：把所选学生统一调整到指定的启用年级。
 */
public record StudentBatchGradeRequest(
        @NotEmpty(message = "请选择学生")
        @Size(max = 100, message = "单次最多调整 100 名学生")
        List<Long> studentIds,
        @NotBlank(message = "请选择目标年级")
        String targetGradeCode) {
}
