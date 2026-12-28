package com.css.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 助手会话 → agent_conversation（按教师 + 区域隔离）。
 * 正文/摘要可在保留期清理时清空，审计主键行保留。
 */
@Data
@TableName("css_agent_conversation")
public class AgentConversation {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long teacherId;

    /** 区域 code：admin / workbench。 */
    private String area;

    private String title;

    private String summary;

    private Long summaryUntilMessageId;

    private LocalDateTime summaryUpdatedAt;

    /** 正文保留期清理时间；非空表示正文已清理。 */
    private LocalDateTime purgedAt;

    @TableField("create_time")
    private LocalDateTime createdAt;

    @TableField("update_time")
    private LocalDateTime updatedAt;
}
