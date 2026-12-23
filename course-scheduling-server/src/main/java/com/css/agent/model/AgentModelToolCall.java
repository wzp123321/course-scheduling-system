package com.css.agent.model;

/**
 * 模型返回的一次工具调用。argumentsJson 必须是 JSON 对象字符串。
 */
public record AgentModelToolCall(String id, String name, String argumentsJson) {
}
