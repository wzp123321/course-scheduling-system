package com.css.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 一次工具调用（由模型 tool_call 解析而来；auditId 可由执行器补齐）。
 */
public record ToolCall(Long auditId, String providerCallId, String toolName, JsonNode arguments) {

    public ToolCall withAuditId(Long newAuditId) {
        return new ToolCall(newAuditId, providerCallId, toolName, arguments);
    }
}
