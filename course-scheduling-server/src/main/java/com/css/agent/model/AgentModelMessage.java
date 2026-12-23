package com.css.agent.model;

import java.util.List;

/**
 * 模型消息（system/user/assistant/tool）。工具结果只以结构化文本 JSON 放入 content。
 */
public record AgentModelMessage(String role, String content, String toolCallId, String name,
                                List<AgentModelToolCall> toolCalls) {

    public static AgentModelMessage system(String content) {
        return new AgentModelMessage("system", content, null, null, null);
    }

    public static AgentModelMessage user(String content) {
        return new AgentModelMessage("user", content, null, null, null);
    }

    public static AgentModelMessage assistant(String content, List<AgentModelToolCall> toolCalls) {
        return new AgentModelMessage("assistant", content, null, null,
                toolCalls == null || toolCalls.isEmpty() ? null : List.copyOf(toolCalls));
    }

    public static AgentModelMessage tool(String toolCallId, String name, String content) {
        return new AgentModelMessage("tool", content, toolCallId, name, null);
    }
}
