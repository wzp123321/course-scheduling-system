package com.css.agent.action;

import com.css.agent.policy.AgentArea;
import com.css.common.enums.SourceClient;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentActionExecutionContext {
    private Long actionId;
    private Long runId;
    private Long conversationId;
    private Long teacherId;
    private AgentArea area;
    private SourceClient source;
    private LocalDateTime now;
    private String traceId;
}
