package com.css.student.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 学生批量导入请求：逐行复用学生建档规则，单次最多 200 行。
 */
public record StudentImportRequest(

        @NotEmpty(message = "导入数据不能为空")
        @Size(max = 200, message = "单次最多导入 200 行")
        List<StudentCreateRequest> rows
) {
}
