package com.css.agent.tool;

import com.css.agent.context.AgentPageContext;
import com.css.agent.policy.AgentArea;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 工具执行上下文：教师身份与区域只来自服务端（JWT / 会话），绝不从模型参数读取。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentToolContext {

    private Long runId;
    private Long conversationId;
    private Long teacherId;
    private AgentArea area;
    /** 服务端东八区"今天"。 */
    private LocalDate today;
    /** 本次调用的服务端时间（测试可注入）。 */
    private LocalDateTime now;
    /** 当前模型调用步数（用于 tool.started 事件）。 */
    private Integer step;
    /** 服务端校验/归一化后的页面上下文；可为 null。 */
    private AgentPageContext pageContext;
    /** 上一条助手消息中的有效澄清候选；可为 null。 */
    private List<ClarifyCandidate> activeCandidates;
    /** 当前模型调用实际下发的工具名集合；null 表示不启用未下发工具守卫（兼容旧调用/单测）。 */
    private Set<String> allowedToolNames;
}
