package com.css.workbench.vo;

import java.util.List;

/**
 * 工作台本月排课响应（api-contract.md §14.2）。
 */
public record WorkbenchLessonListVO(
        String month,
        Long subjectId,
        int total,
        List<WorkbenchLessonVO> lessons) {
}
