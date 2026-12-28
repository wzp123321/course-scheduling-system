package com.css.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 助手运行 → agent_run。
 * 数据库生成列 running_conversation_id 仅用于「同一会话最多一个 RUNNING」的唯一约束，
 * 按设计不映射到本实体，由数据库生成/维护。
 */
@Data
@TableName("css_agent_run")
public class AgentRun {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    private Long teacherId;

    private String area;

    /** RUNNING / WAITING_CONFIRMATION / COMPLETED / FAILED / CANCELLED。 */
    private String status;

    private String clientRequestId;

    private String contextJson;

    /** 模型调用实际下发的工具路由记录 JSON（累计，仅工具名/分组/阶段/原因码，无原文）。 */
    private String toolRouteJson;

    private String model;

    private String promptVersion;

    private String toolSchemaVersion;

    private Integer promptTokens;

    private Integer completionTokens;

    private Integer totalTokens;

    /** 当前模型调用预留 token（未结算；终态/恢复时清零）。 */
    private Integer reservedTokens;

    private Integer modelCalls;

    private Integer stepCount;

    /** 取消标记：0 否 / 1 是。 */
    private Boolean cancelRequested;

    private String errorCode;

    private String errorMessage;

    private Long finalMessageId;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
