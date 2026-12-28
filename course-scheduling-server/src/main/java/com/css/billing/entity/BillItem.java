package com.css.billing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 收费单明细行 → bill_item（分学科 + NORMAL/PRIOR_MONTH；单价快照在此表）。
 */
@Data
@TableName("css_bill_item")
public class BillItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long billId;

    private Long subjectId;

    private String itemType;

    /** 来源月份 YYYY-MM。 */
    private String sourceMonth;

    private Integer lessonCount;

    /** 单价快照（分/节）。 */
    private Integer unitPrice;

    /** 小计（分）= lessonCount × unitPrice。 */
    private Integer subtotal;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
