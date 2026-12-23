package com.css.agent.model;

import java.util.List;

/**
 * 非流式模型响应：文本、零到多个工具调用、结束原因与用量。
 */
public record AgentModelResponse(String content, List<AgentModelToolCall> toolCalls,
                                 String finishReason, AgentModelUsage usage) {

    public AgentModelResponse {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public boolean hasToolCalls() {
        return !toolCalls.isEmpty();
    }

    public AgentModelResponse withUsage(AgentModelUsage newUsage) {
        return new AgentModelResponse(content, toolCalls, finishReason, newUsage);
    }
}
