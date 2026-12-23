package com.css.agent.model;

import java.time.Instant;
import java.util.List;

/**
 * 一次非流式 chat completion 请求。
 *
 * @param deadline 本次运行的总截止时刻（可空）；重试前与调用前检查，避免无意义的额外请求。
 */
public record AgentModelRequest(String model, List<AgentModelMessage> messages,
                                List<AgentModelToolSpec> tools, String toolChoice,
                                Integer maxOutputTokens, Double temperature, Instant deadline) {

    /** 与详设 6 参数签名兼容的便捷构造。 */
    public AgentModelRequest(String model, List<AgentModelMessage> messages,
                             List<AgentModelToolSpec> tools, String toolChoice,
                             Integer maxOutputTokens, Double temperature) {
        this(model, messages, tools, toolChoice, maxOutputTokens, temperature, null);
    }

    public AgentModelRequest withDeadline(Instant newDeadline) {
        return new AgentModelRequest(model, messages, tools, toolChoice, maxOutputTokens, temperature, newDeadline);
    }
}
