package com.css.billing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 未挂账退款 → refund_pending（少上折价次月无收费单可挂时生成）。
 */
@Data
@TableName("css_refund_pending")
public class RefundPending {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long teacherId;

    private Long studentId;

    private Long sourceLessonId;

    /** 来源月份 YYYY-MM（折价发生月份）。 */
    private String sourceMonth;

    /** 金额（分）。 */
    private Integer amount;

    private String status;

    private LocalDateTime processedAt;

    private String remark;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
