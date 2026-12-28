package com.css.lesson.mapper;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 课次列表/详情查询行（LessonMapper 自定义 SQL 的 resultType）：
 * 课次 + 学生姓名 + 学科（经 course）+ 收费单月份 + 来源课次日期 + 是否已有课后记录。
 */
@Data
public class LessonListRow {

    private Long id;

    private Long studentId;

    private String studentName;

    private Long subjectId;

    private String subjectName;

    private Long courseId;

    private LocalDate lessonDate;

    private Long slotId;

    private String slotName;

    private LocalTime slotStart;

    private LocalTime slotEnd;

    private Integer plannedMinutes;

    private Integer actualMinutes;

    private Integer shortMinutes;

    private String status;

    private Boolean pausedPending;

    private String originType;

    private Long originLessonId;

    /** 来源课次日期（LEFT JOIN css_lesson origin 取 lesson_date）。 */
    private LocalDate originLessonDate;

    private LocalDate deferredFromDate;

    private Long billId;

    /** 收费单月份 YYYY-MM（LEFT JOIN css_bill 取 month）。 */
    private String billMonth;

    private String deductionState;

    private Integer deductionAmount;

    private String belongMonth;

    private String remark;

    /** 是否已有课后记录（lesson_note 是否存在）。 */
    private Boolean hasNote;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
