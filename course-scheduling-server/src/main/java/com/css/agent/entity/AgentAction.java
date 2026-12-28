package com.css.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 助手动作 → agent_action（预览/确认/结果；审计主键行保留，正文可清空）。
 * traceId 固定并写入确认执行产生的 operation_log.trace_id。
 */
@Data
@TableName("css_agent_action")
public class AgentAction {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long runId;

    private Long conversationId;

    private Long teacherId;

    private String area;

    /** EXECUTABLE / GUIDED。 */
    private String mode;

    private String kind;

    private String targetType;

    private Long targetId;

    private String payloadJson;

    private String previewJson;

    private String revision;

    private String impactDigest;

    private String status;

    private LocalDateTime expiresAt;

    private LocalDateTime confirmedAt;

    private LocalDateTime executedAt;

    private String resultJson;

    private String errorCode;

    private String errorMessage;

    private String traceId;

    @TableField("create_time")
    private LocalDateTime createdAt;
}
