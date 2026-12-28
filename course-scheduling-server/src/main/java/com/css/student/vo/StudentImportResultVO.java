package com.css.student.vo;

import java.util.ArrayList;
import java.util.List;

/**
 * 学生批量导入结果：逐行处理，失败行不影响其他行。
 */
public record StudentImportResultVO(
        int total,
        int success,
        int failed,
        List<StudentImportErrorVO> errors
) {
    public StudentImportResultVO(int total, int success, List<StudentImportErrorVO> errors) {
        this(total, success, errors.size(), errors);
    }

    public static StudentImportResultVO empty() {
        return new StudentImportResultVO(0, 0, 0, new ArrayList<>());
    }
}
