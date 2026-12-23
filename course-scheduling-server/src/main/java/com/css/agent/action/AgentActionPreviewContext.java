package com.css.agent.action;

import com.css.agent.policy.AgentArea;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 只读预览/重算上下文：教师与区域来自服务端。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentActionPreviewContext {
    private Long teacherId;
    private AgentArea area;
    private LocalDateTime now;
    private LocalDate today;
    private Long runId;
    private Long conversationId;
}
