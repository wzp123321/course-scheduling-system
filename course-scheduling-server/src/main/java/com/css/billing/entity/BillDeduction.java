package com.css.billing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 少上折价扣减明细 → bill_deduction（每笔折价只入账一张收费单）。
 */
@Data
@TableName("css_bill_deduction")
public class BillDeduction {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long billId;

    private Long lessonId;

    private Long studentId;

    private Long subjectId;

    /** 来源月份 YYYY-MM（折价课次所属月）。 */
    private String sourceMonth;

    private Integer shortMinutes;

    private Integer plannedMinutes;

    /** 扣减金额（分，正数表示从总额中扣减）。 */
    private Integer deductionAmount;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
