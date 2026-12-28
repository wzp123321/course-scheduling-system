package com.css.billing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 退费单明细行 → refund_item（分学科；单价快照；仅 create_time）。
 */
@Data
@TableName("css_refund_item")
public class RefundItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long refundId;

    private Long subjectId;

    private Integer lessonCount;

    private Integer unitPrice;

    private Integer subtotal;

    @TableField("create_time")
    private LocalDateTime createdAt;
}
