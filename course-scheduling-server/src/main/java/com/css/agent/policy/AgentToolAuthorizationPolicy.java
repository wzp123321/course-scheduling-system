package com.css.agent.policy;

import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.ToolCallException;
import com.css.agent.tool.ToolErrorCode;
import com.css.agent.tool.ToolSchemaValidator;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

/**
 * 工具授权：拒绝跨区域工具与模型注入的教师身份参数。未知工具由执行器最先拦截。
 */
@Component
public class AgentToolAuthorizationPolicy {

    private final AgentAreaPolicy areaPolicy;
    private final ToolSchemaValidator schemaValidator;

    public AgentToolAuthorizationPolicy(AgentAreaPolicy areaPolicy, ToolSchemaValidator schemaValidator) {
        this.areaPolicy = areaPolicy;
        this.schemaValidator = schemaValidator;
    }

    public boolean allows(AgentArea area, AgentTool tool) {
        return areaPolicy.allows(area, tool);
    }

    /**
     * 区域授权 + 禁止 teacherId/teacher_id 参数。
     *
     * @throws ToolCallException TOOL_NOT_ALLOWED / INVALID_ARGUMENTS
     */
    public void assertAllowed(AgentToolContext ctx, AgentTool tool, JsonNode arguments) {
        AgentArea area = ctx == null ? null : ctx.getArea();
        if (area == null || tool == null || !areaPolicy.allows(area, tool)) {
            throw new ToolCallException(ToolErrorCode.TOOL_NOT_ALLOWED, "当前区域不允许调用该工具");
        }
        if (schemaValidator.containsForbiddenProperty(arguments)) {
            throw new ToolCallException(ToolErrorCode.INVALID_ARGUMENTS, "工具参数不能指定教师身份");
        }
    }
}
