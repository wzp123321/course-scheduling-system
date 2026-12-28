package com.css.lesson.mapper;

import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/**
 * 课次列表/详情查询条件（LessonMapper 自定义 SQL 入参）。
 * 状态过滤：statusCode 精确匹配；pausedOnly 追加 paused_pending=1；liveOnly 追加 status IN liveStatuses（取自 LessonQuery.LIVE）。
 */
@Data
public class LessonListQuery {

    private Long teacherId;

    /** 指定时仅查该课次（详情用）。 */
    private Long lessonId;

    /** month 解析后的月初/月末（作用于 lesson_date，闭区间）。 */
    private LocalDate monthStart;

    private LocalDate monthEnd;

    private LocalDate startDate;

    private LocalDate endDate;

    private Long studentId;

    private String keyword;

    private Long subjectId;

    private String statusCode;

    private boolean pausedOnly;

    private boolean liveOnly;

    private List<String> liveStatuses;

    /** 顺延归属月份（YYYY-MM）；用于查本月产生的待排/已补记录。 */
    private String belongMonth;

    /** 归属月份严格早于该值；用于跨月历史未补计数。 */
    private String belongMonthBefore;

    /** 精确状态集合（与 liveOnly/statusCode 互斥使用）。 */
    private List<String> statuses;
}
