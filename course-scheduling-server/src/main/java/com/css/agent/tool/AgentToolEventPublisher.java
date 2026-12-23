package com.css.agent.tool;

import com.css.agent.entity.AgentToolCall;

/**
 * 工具事件发布扩展点（可选 Bean）：由运行层实现并委托 AgentRunEventService 写 tool.started / tool.completed。
 * <p>若不存在实现，执行器只写审计，不发布事件（由运行层自行发布时避免重复）。</p>
 */
public interface AgentToolEventPublisher {

    void publishStarted(AgentToolCall call, AgentTool tool, AgentToolContext ctx);

    void publishCompleted(AgentToolCall call, ToolOutcome outcome, AgentToolContext ctx);
}
