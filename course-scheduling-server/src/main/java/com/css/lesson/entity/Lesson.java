package com.css.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 课次 → lesson（教学与账务唯一事实源；状态字段存枚举 code）。
 */
@Data
@TableName("css_lesson")
public class Lesson {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long teacherId;

    private Long studentId;

    private Long courseId;

    /** 上课日期；DEFERRED_PENDING（顺延待排）为 null。 */
    private LocalDate lessonDate;

    private Long slotId;

    private String slotName;

    private LocalTime slotStart;

    private LocalTime slotEnd;

    private Integer plannedMinutes;

    private Integer actualMinutes;

    private Integer shortMinutes;

    private String status;

    private Long billId;

    private String originType;

    private Long originLessonId;

    /** 顺延原日期：进入待排时从原课次复制；暂停恢复在清空 lesson_date 前保留；历史不可追溯为 null。 */
    private LocalDate deferredFromDate;

    /** 暂停待排标记：true=学生暂停期间挂起（状态仍为 PENDING）。 */
    private Boolean pausedPending;

    /** 少上折价状态 code：null 无折价 / PENDING / BILLED / UNBILLED_REFUND。 */
    private String deductionState;

    private Integer deductionAmount;

    /** 归属月份 YYYY-MM。 */
    private String belongMonth;

    private String remark;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
