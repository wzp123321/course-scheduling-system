package com.css.agent.tool;

import com.css.agent.policy.AgentArea;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Set;
import java.util.function.BiFunction;

/**
 * 工具定义：名称、标题、说明、分组/类型/区域白名单、JSON Schema 与处理器。
 */
public record AgentTool(String name, String title, String description, AgentToolGroup group, ToolType type,
                        Set<AgentArea> areas, ObjectNode inputSchema,
                        BiFunction<AgentToolContext, JsonNode, ToolOutcome> handler) {
}
