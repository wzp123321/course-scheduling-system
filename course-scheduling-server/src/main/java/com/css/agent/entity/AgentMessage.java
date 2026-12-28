package com.css.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 助手消息 → agent_message（role: USER / ASSISTANT / ACTION_RESULT）。
 * 正文与 metaJson 可在保留期清理时清空。
 */
@Data
@TableName("css_agent_message")
public class AgentMessage {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    private Long runId;

    private Long teacherId;

    private String role;

    private String content;

    /** 结构化元数据 JSON：澄清候选、敏感内容提示等。 */
    private String metaJson;

    private Long actionId;

    @TableField("create_time")
    private LocalDateTime createdAt;
}
