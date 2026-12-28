package com.css.billing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 收费单 → bill（每生每月最多一张）。
 */
@Data
@TableName("css_bill")
public class Bill {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long teacherId;

    private Long studentId;

    /** 收费月份 YYYY-MM。 */
    private String month;

    /** 总额（分）。 */
    private Integer totalAmount;

    private String status;

    private LocalDate paidDate;

    private String remark;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
