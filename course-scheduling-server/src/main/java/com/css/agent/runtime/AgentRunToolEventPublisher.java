package com.css.agent.runtime;

import com.css.agent.entity.AgentToolCall;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.AgentToolEventPublisher;
import com.css.agent.tool.ToolOutcome;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 把工具执行器发布的 tool.started/tool.completed 转为持久事件（toolCallId=agent_tool_call.id）。
 * 运行循环不再重复发布这两类事件。
 */
@Component
public class AgentRunToolEventPublisher implements AgentToolEventPublisher {

    private final AgentRunEventService eventService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AgentRunToolEventPublisher(AgentRunEventService eventService, ObjectMapper objectMapper, Clock agentClock) {
        this.eventService = eventService;
        this.objectMapper = objectMapper;
        this.clock = agentClock;
    }

    @Override
    public void publishStarted(AgentToolCall call, AgentTool tool, AgentToolContext ctx) {
        if (call == null || call.getRunId() == null || tool == null) {
            return;
        }
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("toolCallId", call.getId());
        payload.put("toolName", tool.name());
        payload.put("toolGroup", tool.group() == null ? null : tool.group().name());
        payload.put("toolType", tool.type() == null ? null : tool.type().name());
        payload.put("step", ctx == null || ctx.getStep() == null ? 0 : ctx.getStep());
        eventService.append(call.getRunId(), "tool.started", payload);
    }

    @Override
    public void publishCompleted(AgentToolCall call, ToolOutcome outcome, AgentToolContext ctx) {
        if (call == null || call.getRunId() == null) {
            return;
        }
        long durationMs = 0L;
        if (call.getCreatedAt() != null) {
            durationMs = Math.max(0L, Duration.between(call.getCreatedAt(), LocalDateTime.now(clock)).toMillis());
        }
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("toolCallId", call.getId());
        payload.put("toolName", call.getToolName());
        payload.put("status", outcome != null && outcome.ok() ? "SUCCEEDED" : "FAILED");
        payload.put("durationMs", durationMs);
        if (outcome != null && outcome.error() != null && outcome.error().code() != null) {
            payload.put("errorCode", outcome.error().code().name());
        } else {
            payload.putNull("errorCode");
        }
        payload.set("objectIds", outcome == null || outcome.objectIds() == null
                ? objectMapper.createArrayNode() : objectMapper.valueToTree(outcome.objectIds()));
        eventService.append(call.getRunId(), "tool.completed", payload);
    }
}
