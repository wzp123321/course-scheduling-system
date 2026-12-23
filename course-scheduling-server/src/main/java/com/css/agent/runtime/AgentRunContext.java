package com.css.agent.runtime;

import com.css.agent.context.AgentPageContext;
import com.css.agent.policy.AgentArea;
import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ClarifyCandidateBlock;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 单次运行的内存上下文（只在 worker 线程内可变）。教师/区域只由服务端创建时确定。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentRunContext {

    private Long runId;
    private Long conversationId;
    private Long teacherId;
    private Long userMessageId;
    private AgentArea area;
    private LocalDate today;
    private LocalDateTime deadline;
    private int step;
    private int toolCalls;
    private boolean writeLocked;
    private boolean sensitiveDataSent;
    private int summaryCalls;
    private List<ClarifyCandidate> activeCandidates;
    private AgentPageContext pageContext;
    private ClarifyCandidateBlock pendingClarify;
}
