package com.css.student.vo;

import java.util.List;

/**
 * 学生状态操作结果（api-contract.md §5.6 StudentStateResultVO）：
 * 结课 / 暂停 / 恢复 / 退课 / 复课统一返回原状态、新状态、课程 ID、受影响课次数与退课结算结果。
 * settlement 仅退课非空。
 */
public record StudentStateResultVO(
        Long studentId,
        String fromStatus,
        String fromStatusLabel,
        String toStatus,
        String toStatusLabel,
        List<Long> courseIds,
        Integer affectedLessonCount,
        WithdrawSettlementVO settlement) {
}
