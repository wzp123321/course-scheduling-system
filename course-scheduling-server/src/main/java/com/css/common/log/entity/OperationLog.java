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
@TableName("operation_log")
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

    /** 扩展信息 JSON 字符串。 */
    private String extra;

    private Long actorId;

    private String sourceClient;

    /** 执行链路 ID（可空）：助手动作固定 trace；普通请求/旧数据为 null。始终写入该列（null 也显式写入）。 */
    @TableField(insertStrategy = FieldStrategy.ALWAYS)
    private String traceId;

    private LocalDateTime createdAt;
}
