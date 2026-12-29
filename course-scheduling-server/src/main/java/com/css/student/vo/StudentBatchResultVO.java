package com.css.student.vo;

import java.util.List;

/**
 * 学生批量操作结果：全部成功才返回，任一条失败则整批回滚。
 */
public record StudentBatchResultVO(int count, List<Long> studentIds) {
}
