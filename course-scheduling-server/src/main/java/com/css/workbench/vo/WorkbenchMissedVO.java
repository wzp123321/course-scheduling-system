package com.css.workbench.vo;

import java.util.List;

/**
 * 工作台上月漏点响应（api-contract.md §14.3）。
 * lessons 为当前页数据，total 为筛选后总条数。
 */
public record WorkbenchMissedVO(
        String month,
        int total,
        List<WorkbenchLessonVO> lessons,
        int page,
        int size) {

    /** 兼容助手工具与既有调用方：返回全量，page=1，size=max(total,1)。 */
    public WorkbenchMissedVO(String month, int total, List<WorkbenchLessonVO> lessons) {
        this(month, total, lessons, 1, Math.max(total, 1));
    }
}
