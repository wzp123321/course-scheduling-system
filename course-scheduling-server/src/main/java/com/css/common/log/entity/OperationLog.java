package com.css.common.log.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 操作记录 → operation_log（统一留痕，只追加）。
 */
@Data
@TableName("css_operation_log")
public class OperationLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long teacherId;

    private Long studentId;

    private String objectType;

    private Long objectId;

    private String action;

    private String fromStatus;

    private String toStatus;

    private String remark;

    /** 结构化异常原因（仅请假/改判请假以及暂停联动的 pause-pending/resume 记录写入）。 */
    private String reasonType;

    private String reasonDetail;

    /** 暂停课次记录指向 STUDENT_PAUSE 主记录，附件统一从主记录读取。 */
    private Long reasonSourceLogId;

    /** 扩展信息 JSON 字符串。 */
    private String extra;

    private Long actorId;

    private String sourceClient;

    /** 执行链路 ID（可空）：助手动作固定 trace；普通请求/旧数据为 null。始终写入该列（null 也显式写入）。 */
    @TableField(insertStrategy = FieldStrategy.ALWAYS)
    private String traceId;

    @TableField("create_time")
    private LocalDateTime createdAt;
}
