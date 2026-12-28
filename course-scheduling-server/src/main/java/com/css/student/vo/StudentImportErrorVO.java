package com.css.student.vo;

/**
 * 学生导入失败行明细（row 为 Excel 行号，从 2 开始）。
 */
public record StudentImportErrorVO(
        int row,
        String name,
        String message
) {
}
