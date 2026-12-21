package com.css.workbench.vo;

import java.util.List;

/**
 * 工作台上月漏点响应（api-contract.md §14.3）。
 */
public record WorkbenchMissedVO(
        String month,
        int total,
        List<WorkbenchLessonVO> lessons) {
}
