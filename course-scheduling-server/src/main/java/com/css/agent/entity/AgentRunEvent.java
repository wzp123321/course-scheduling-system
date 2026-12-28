package com.css.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 助手运行事件 → agent_run_event（(run_id, seq) 唯一，用于 SSE 补发）。
 */
@Data
@TableName("css_agent_run_event")
public class AgentRunEvent {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long runId;

    /** 运行内序号，从 1 连续递增。 */
    private Integer seq;

    private String eventType;

    private String payloadJson;

    @TableField("create_time")
    private LocalDateTime createdAt;
}
