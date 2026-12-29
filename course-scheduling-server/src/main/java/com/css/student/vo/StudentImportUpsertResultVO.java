package com.css.student.vo;

import java.util.List;

/**
 * 学生批量导入（支持更新与查重）结果：逐行处理，失败行不影响其他行。
 *
 * @param total   总行数
 * @param created 新增学生数
 * @param updated 更新学生数
 * @param failed  失败行数
 * @param errors  失败行明细
 */
public record StudentImportUpsertResultVO(
        int total,
        int created,
        int updated,
        int failed,
        List<StudentImportErrorVO> errors) {
}
