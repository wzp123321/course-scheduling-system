package com.css.workbench.vo;

import java.time.LocalDate;
import java.util.List;

/**
 * 工作台本月排课响应（api-contract.md §14.2）。
 * lessons 为当前页数据，total 为筛选后整月总条数；weeklyCounts 为整月 5 个周桶统计，不受翻页影响。
 */
public record WorkbenchLessonListVO(
        String month,
        Long subjectId,
        int total,
        List<WorkbenchLessonVO> lessons,
        int page,
        int size,
        int[] weeklyCounts) {

    /** 兼容助手工具与既有调用方：返回全量，page=1，size=max(total,1)。 */
    public WorkbenchLessonListVO(String month, Long subjectId, int total, List<WorkbenchLessonVO> lessons) {
        this(month, subjectId, total, lessons, 1, Math.max(total, 1), weeklyCountsOf(lessons));
    }

    public static int[] weeklyCountsOf(List<WorkbenchLessonVO> lessons) {
        int[] buckets = new int[5];
        if (lessons == null) {
            return buckets;
        }
        for (WorkbenchLessonVO lesson : lessons) {
            LocalDate date = lesson.lessonDate();
            if (date == null) {
                continue;
            }
            int day = date.getDayOfMonth();
            buckets[Math.min((day - 1) / 7, buckets.length - 1)]++;
        }
        return buckets;
    }
}
