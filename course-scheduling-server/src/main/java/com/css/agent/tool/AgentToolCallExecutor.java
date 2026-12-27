package com.css.agent.tool;

import com.css.agent.entity.AgentToolCall;
import com.css.agent.policy.AgentClarificationPolicy;
import com.css.agent.policy.AgentToolAuthorizationPolicy;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 工具调用执行器（design-detail §2.2）：
 * 查表 → 区域/参数授权 → schema 校验 → 澄清候选校验 → 审计开始 + tool.started → handler →
 * 结果整形/截断 → 审计终态 + tool.completed。
 * <p>教师身份只取 ctx.teacherId（JWT/服务端），模型参数中的 teacherId 一律拒绝；工具失败以 ToolOutcome 返回，不抛给运行循环。</p>
 */
@Component
public class AgentToolCallExecutor {

    private static final Logger log = LoggerFactory.getLogger(AgentToolCallExecutor.class);

    private final AgentToolRegistry registry;
    private final ToolSchemaValidator schemaValidator;
    private final ToolResultShaper resultShaper;
    private final AgentToolAuditService auditService;
    private final AgentToolAuthorizationPolicy authorizationPolicy;
    private final AgentClarificationPolicy clarificationPolicy;
    private final ObjectProvider<AgentToolEventPublisher> eventPublisher;

    public AgentToolCallExecutor(AgentToolRegistry registry,
                                 ToolSchemaValidator schemaValidator,
                                 ToolResultShaper resultShaper,
                                 AgentToolAuditService auditService,
                                 AgentToolAuthorizationPolicy authorizationPolicy,
                                 AgentClarificationPolicy clarificationPolicy,
                                 ObjectProvider<AgentToolEventPublisher> eventPublisher) {
        this.registry = registry;
        this.schemaValidator = schemaValidator;
        this.resultShaper = resultShaper;
        this.auditService = auditService;
        this.authorizationPolicy = authorizationPolicy;
        this.clarificationPolicy = clarificationPolicy;
        this.eventPublisher = eventPublisher;
    }

    public ToolOutcome execute(AgentToolContext ctx, ToolCall call) {
        long startedAt = System.nanoTime();
        if (ctx == null || ctx.getTeacherId() == null || ctx.getArea() == null) {
            return ToolOutcome.failure(ToolErrorCode.INTERNAL, "工具执行上下文缺少教师身份或区域");
        }
        if (call == null || call.toolName() == null || call.toolName().isBlank()) {
            return ToolOutcome.failure(ToolErrorCode.UNKNOWN_TOOL, "未知工具");
        }
        Optional<AgentTool> found = registry.find(call.toolName());
        if (found.isEmpty()) {
            return ToolOutcome.failure(ToolErrorCode.UNKNOWN_TOOL, "未知工具: " + safeToolName(call.toolName()));
        }
        AgentTool tool = found.get();
        // 未下发工具守卫（design-detail §4.3 / D10）：在查表之后、审计与任何校验/执行之前拒绝；
        // allowedToolNames 为 null 时保持既有行为。路由只收窄可用工具，不替代区域/类型/候选校验。
        Set<String> allowedToolNames = ctx.getAllowedToolNames();
        if (allowedToolNames != null && !allowedToolNames.contains(tool.name())) {
            return ToolOutcome.failure(ToolErrorCode.TOOL_NOT_ALLOWED, "该工具本轮未下发");
        }
        AgentToolCall auditRow = auditService.begin(ctx, call, tool);
        AgentToolEventPublisher publisher = eventPublisher.getIfAvailable();
        publishStarted(publisher, auditRow, tool, ctx);

        JsonNode arguments = call.arguments();
        if (arguments == null || arguments.isNull()) {
            arguments = JsonNodeFactory.instance.objectNode();
        }
        ToolOutcome outcome;
        try {
            if (!arguments.isObject()) {
                throw new ToolCallException(ToolErrorCode.INVALID_ARGUMENTS, "工具参数必须为 JSON 对象");
            }
            authorizationPolicy.assertAllowed(ctx, tool, arguments);
            List<String> errors = schemaValidator.validate(tool.inputSchema(), arguments);
            if (!errors.isEmpty()) {
                String detail = errors.size() > 3 ? String.join("；", errors.subList(0, 3)) : String.join("；", errors);
                throw new ToolCallException(ToolErrorCode.INVALID_ARGUMENTS, "参数校验失败：" + detail);
            }
            clarificationPolicy.assertReferenceAllowed(ctx, tool, arguments);
            outcome = tool.handler().apply(ctx, arguments);
            if (outcome == null) {
                outcome = ToolOutcome.failure(ToolErrorCode.INTERNAL, "工具未返回结果");
            }
            outcome = resultShaper.shape(outcome);
        } catch (ToolCallException ex) {
            outcome = ToolOutcome.failure(ex.code(), ex.getMessage());
        } catch (BizException ex) {
            outcome = mapBizException(ex);
        } catch (IllegalArgumentException ex) {
            outcome = ToolOutcome.failure(ToolErrorCode.INVALID_ARGUMENTS, ex.getMessage() == null
                    ? "参数校验失败" : ex.getMessage());
        } catch (Exception ex) {
            // 只记录工具名与异常类型，不记录参数/结果原文
            log.warn("工具执行异常 tool={} exception={}", tool.name(), ex.getClass().getSimpleName());
            outcome = ToolOutcome.failure(ToolErrorCode.INTERNAL, "工具执行失败，请稍后重试");
        }

        long durationMs = Math.max(0L, (System.nanoTime() - startedAt) / 1_000_000L);
        try {
            auditService.complete(auditRow, outcome, durationMs, LocalDateTime.now());
        } catch (Exception ex) {
            log.warn("工具审计更新失败 tool={} exception={}", tool.name(), ex.getClass().getSimpleName());
        }
        publishCompleted(publisher, auditRow, outcome, ctx);
        return outcome;
    }

    private ToolOutcome mapBizException(BizException ex) {
        ErrorCode code = ex.getErrorCode();
        int numeric = code == null ? ErrorCode.INTERNAL_ERROR.getCode() : code.getCode();
        if (numeric == ErrorCode.NOT_FOUND.getCode()) {
            return ToolOutcome.failure(ToolErrorCode.OBJECT_NOT_FOUND, "对象不存在或无权访问");
        }
        if (numeric == ErrorCode.PARAM_INVALID.getCode() || numeric == ErrorCode.DATE_FORMAT_INVALID.getCode()) {
            return ToolOutcome.failure(ToolErrorCode.INVALID_ARGUMENTS, ex.getMessage());
        }
        return ToolOutcome.failure(ToolErrorCode.BUSINESS_REJECTED, ex.getMessage());
    }

    private void publishStarted(AgentToolEventPublisher publisher, AgentToolCall row, AgentTool tool,
                                AgentToolContext ctx) {
        if (publisher == null) {
            return;
        }
        try {
            publisher.publishStarted(row, tool, ctx);
        } catch (Exception ex) {
            log.warn("tool.started 发布失败 tool={} exception={}", tool.name(), ex.getClass().getSimpleName());
        }
    }

    private void publishCompleted(AgentToolEventPublisher publisher, AgentToolCall row, ToolOutcome outcome,
                                  AgentToolContext ctx) {
        if (publisher == null) {
            return;
        }
        try {
            publisher.publishCompleted(row, outcome, ctx);
        } catch (Exception ex) {
            log.warn("tool.completed 发布失败 tool={} exception={}", row.getToolName(), ex.getClass().getSimpleName());
        }
    }

    private static String safeToolName(String name) {
        return name.length() <= 64 ? name : name.substring(0, 64);
    }
}
