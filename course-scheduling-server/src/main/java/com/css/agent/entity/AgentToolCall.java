package com.css.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 工具调用审计 → agent_tool_call（只存元数据和对象 ID，不存参数/结果原文）。
 */
@Data
@TableName("css_agent_tool_call")
public class AgentToolCall {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long runId;

    private String providerCallId;

    private String toolName;

    /** READ_ONLY / PREPARE / GUIDE。 */
    private String toolType;

    /** STUDENT / TEACHING / FINANCE / WORKBENCH / GUIDANCE。 */
    private String toolGroup;

    /** RUNNING / SUCCEEDED / FAILED。 */
    private String status;

    private String argumentsDigest;

    private String objectIdsJson;

    private String dataCategories;

    private Integer durationMs;

    private String errorCode;

    @TableField("create_time")
    private LocalDateTime createdAt;

    private LocalDateTime finishedAt;
}
