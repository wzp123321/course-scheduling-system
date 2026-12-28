package com.css.agent.runtime;

import com.css.agent.context.AgentPageContext;
import com.css.agent.policy.AgentArea;
import com.css.agent.tool.AgentToolRouteDecision;
import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ClarifyCandidateBlock;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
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
    /** 已生效的二阶段补发次数（0 起，仅在实际新增工具时递增）。 */
    private int routeExpansions;
    /** 当前用户消息在会话内的 1 起轮次序号；0 表示未计算/异常，写 meta 时按 null 处理。 */
    private int userTurnIndex;
    /** 当前生效的工具路由决策（每次模型调用按当前步数复用/替换）。 */
    private AgentToolRouteDecision toolRouteDecision;
    /** 累计路由条目（只存在于单 run 内存，不落库、不进 SSE）。 */
    @Builder.Default
    private List<AgentToolRouteJournal.RouteEntry> routeEntries = new ArrayList<>();
    /** 最近一次序列化的 tool_route_json 缓存。 */
    private String toolRouteJson;
}
