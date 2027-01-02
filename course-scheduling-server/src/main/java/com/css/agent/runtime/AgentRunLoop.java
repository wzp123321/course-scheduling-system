package com.css.agent.runtime;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.action.AgentActionService;
import com.css.agent.config.AgentProperties;
import com.css.agent.context.AgentClarificationMetaCodec;
import com.css.agent.entity.AgentAction;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.model.AgentModelClient;
import com.css.agent.model.AgentModelException;
import com.css.agent.model.AgentStreamAbortException;
import com.css.agent.model.AgentModelMessage;
import com.css.agent.model.AgentModelRequest;
import com.css.agent.model.AgentModelResponse;
import com.css.agent.model.AgentModelToolCall;
import com.css.agent.model.AgentModelToolSpec;
import com.css.agent.model.AgentModelUsage;
import com.css.agent.model.AgentTokenEstimator;
import com.css.agent.policy.AgentPrivacyMetaPolicy;
import com.css.agent.service.AgentQuotaService;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolCallExecutor;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.AgentToolRegistry;
import com.css.agent.tool.AgentToolRouteDecision;
import com.css.agent.tool.AgentToolRouteSelector;
import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ClarifyCandidateBlock;
import com.css.agent.tool.ToolCall;
import com.css.agent.tool.ToolOutcome;
import com.css.agent.tool.ToolType;
import com.css.agent.vo.AgentActionVO;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 运行循环：服务端历史/摘要/未终态动作 → 模型 → 只读工具结果回送 → 继续；
 * PREPARE/GUIDE 一经成功调用立即持久化结果并终止本轮；最终文本落 ASSISTANT 消息；
 * 写准备失败时最多再做一次无工具的文本解释。每步前检查取消/总时限/步数上限，模型不得执行业务写操作。
 */
@Component
public class AgentRunLoop {

    private static final Logger log = LoggerFactory.getLogger(AgentRunLoop.class);
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final AgentProperties properties;
    private final AgentModelClient modelClient;
    private final AgentQuotaService quotaService;
    private final AgentRunMapper runMapper;
    private final AgentConversationMapper conversationMapper;
    private final AgentMessageMapper messageMapper;
    private final AgentRunEventService eventService;
    private final AgentToolRegistry toolRegistry;
    private final AgentToolCallExecutor toolExecutor;
    private final AgentActionService actionService;
    private final AgentPromptBuilder promptBuilder;
    private final AgentConversationSummarizer summarizer;
    private final AgentRunFinisher runFinisher;
    private final AgentRunTerminalizer terminalizer;
    private final AgentPrivacyMetaPolicy privacyMetaPolicy;
    private final ObjectMapper objectMapper;
    private final AgentToolRouteSelector routeSelector;
    private final AgentToolRouteJournal routeJournal = new AgentToolRouteJournal();
    private final Clock clock;

    public AgentRunLoop(AgentProperties properties, AgentModelClient modelClient, AgentQuotaService quotaService,
                        AgentRunMapper runMapper, AgentConversationMapper conversationMapper,
                        AgentMessageMapper messageMapper, AgentRunEventService eventService,
                        AgentToolRegistry toolRegistry, AgentToolCallExecutor toolExecutor,
                        AgentActionService actionService, AgentPromptBuilder promptBuilder,
                        AgentConversationSummarizer summarizer, AgentRunFinisher runFinisher,
                        AgentRunTerminalizer terminalizer, AgentPrivacyMetaPolicy privacyMetaPolicy,
                        ObjectMapper objectMapper, AgentToolRouteSelector routeSelector, Clock agentClock) {
        this.properties = properties;
        this.modelClient = modelClient;
        this.quotaService = quotaService;
        this.runMapper = runMapper;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.eventService = eventService;
        this.toolRegistry = toolRegistry;
        this.toolExecutor = toolExecutor;
        this.actionService = actionService;
        this.promptBuilder = promptBuilder;
        this.summarizer = summarizer;
        this.runFinisher = runFinisher;
        this.terminalizer = terminalizer;
        this.privacyMetaPolicy = privacyMetaPolicy;
        this.objectMapper = objectMapper;
        this.routeSelector = routeSelector;
        this.clock = agentClock;
    }

    public void execute(AgentRunContext ctx) {
        Long runId = ctx.getRunId();
        AgentRun run = runMapper.selectById(runId);
        if (run == null || !AgentRunStatus.RUNNING.name().equals(run.getStatus())) {
            return;
        }
        LocalDateTime startedAt = run.getStartedAt() == null ? LocalDateTime.now(clock) : run.getStartedAt();
        ObjectNode started = objectMapper.createObjectNode();
        started.put("conversationId", ctx.getConversationId());
        started.put("area", ctx.getArea() == null ? run.getArea() : ctx.getArea().code());
        started.put("status", AgentRunStatus.RUNNING.name());
        started.put("startedAt", startedAt.format(TIME_FORMAT));
        eventService.append(runId, "run.started", started);

        AgentConversation conversation = conversationMapper.selectById(ctx.getConversationId());
        if (conversation == null || !ctx.getTeacherId().equals(conversation.getTeacherId())) {
            terminalizer.fail(runId, ErrorCode.INTERNAL_ERROR, "助手会话不可用，请重新发起");
            return;
        }
        if (ctx.getUserMessageId() != null) {
            summarizer.maybeSummarize(ctx, conversation);
            conversation = conversationMapper.selectById(ctx.getConversationId());
            if (conversation == null) {
                terminalizer.fail(runId, ErrorCode.INTERNAL_ERROR, "助手会话不可用，请重新发起");
                return;
            }
        }

        List<AgentModelMessage> messages = buildPromptMessages(ctx, conversation);
        // 工具路由以当前触发的 USER 消息为准（不是历史消息）；查不到时按空消息处理。
        AgentMessage currentUserMessage = ctx.getUserMessageId() == null ? null
                : messageMapper.selectById(ctx.getUserMessageId());
        String userMessageContent = currentUserMessage == null ? null : currentUserMessage.getContent();

        // 最近一次 clarify 工具调用的入参，跨 while 轮次保留，供 clarify 后的 completeText 推导 selectionMode。
        Map<String, ?> clarifyToolArguments = null;
        while (true) {
            if (!checkRunGuard(ctx, runId)) {
                return;
            }

            boolean explainOnly = ctx.isWriteLocked();
            int callStep = ctx.getStep() + 1;
            AgentToolRouteDecision decision = resolveRouteDecision(ctx, callStep, explainOnly, userMessageContent);
            ctx.setToolRouteDecision(decision);
            routeJournal.append(ctx, decision);
            List<AgentModelToolSpec> tools = explainOnly ? List.of() : buildToolSpecs(decision.toolNames());
            String toolChoice = explainOnly ? "none" : "auto";
            AgentModelRequest request = new AgentModelRequest(properties.getModel(), List.copyOf(messages),
                    tools, toolChoice, properties.getMaxOutputTokens(), properties.getTemperature(),
                    Instant.ofEpochMilli(ctx.getDeadline().atZone(ZONE).toInstant().toEpochMilli()));
            int estimatedPrompt = AgentTokenEstimator.estimatePrompt(request);
            AgentModelResponse response = callModelWithQuota(ctx, runId, request, estimatedPrompt);
            if (response == null) {
                return;
            }

            ctx.setStep(ctx.getStep() + 1);
            runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                    .eq(AgentRun::getId, runId)
                    .set(AgentRun::getStepCount, ctx.getStep())
                    .set(AgentRun::getToolRouteJson, routeJournal.currentJson(ctx))
                    .set(AgentRun::getUpdatedAt, LocalDateTime.now(clock)));

            if (!checkRunAlive(ctx, runId)) {
                return;
            }
            boolean hasText = response.content() != null && !response.content().isBlank();
            List<AgentModelToolCall> calls = response.toolCalls() == null ? List.of() : response.toolCalls();
            if (calls.isEmpty()) {
                if (!hasText) {
                    terminalizer.fail(runId, ErrorCode.AGENT_MODEL_UNAVAILABLE, "模型返回内容无法处理");
                    return;
                }
                // 触发 A：拒答/能力不足线索 + 新分组 → 补发一次并继续；不重置步数/配额/时限检查。
                if (!explainOnly && maybeExpandAfterText(ctx, userMessageContent, response.content())) {
                    messages.add(AgentModelMessage.assistant(response.content(), List.of()));
                    continue;
                }
                completeText(ctx, response.content(), clarifyToolArguments);
                return;
            }
            if (calls.size() > properties.getMaxToolCallsPerModelResponse() || explainOnly) {
                terminalizer.fail(runId, ErrorCode.AGENT_MODEL_UNAVAILABLE, "模型返回内容无法处理");
                return;
            }

            ToolBatch batch = executeToolCalls(ctx, runId, calls);
            if (batch.terminated()) {
                return;
            }
            if (batch.clarifyArguments() != null) {
                clarifyToolArguments = batch.clarifyArguments();
            }
            // 已执行的调用（只读，或包含失败的写准备）连同结果回送模型
            List<AgentModelToolCall> executedCalls = batch.executedCalls();
            List<ToolOutcome> outcomes = batch.outcomes();
            messages.add(AgentModelMessage.assistant(response.content(), executedCalls));
            for (int i = 0; i < executedCalls.size(); i++) {
                messages.add(toolMessage(executedCalls.get(i), outcomes.get(i)));
            }
            if (!batch.writeFailed()) {
                // 触发 B：本轮只读工具全部成功且结果命中未覆盖业务域 → 补发一次后继续使用新工具集。
                if (!ctx.isWriteLocked() && isReadOnlySuccess(executedCalls, outcomes)) {
                    maybeExpandAfterReadResults(ctx, userMessageContent, outcomes);
                }
                continue;
            }
            // writeLocked 已在上面置 true；下一轮 explainOnly 只做一次无工具文本回答
        }
    }

    private List<AgentModelMessage> buildPromptMessages(AgentRunContext ctx, AgentConversation conversation) {
        List<AgentMessage> recent = messageMapper.selectList(new LambdaQueryWrapper<AgentMessage>()
                .eq(AgentMessage::getConversationId, ctx.getConversationId())
                .eq(AgentMessage::getTeacherId, ctx.getTeacherId())
                .orderByDesc(AgentMessage::getId)
                .last("LIMIT 200"));
        List<AgentMessage> orderedRecent = recent == null ? new ArrayList<>() : new ArrayList<>(recent);
        Collections.reverse(orderedRecent);
        List<AgentAction> openActions = actionService.openByConversation(ctx.getTeacherId(),
                ctx.getConversationId(), LocalDateTime.now(clock));
        return new ArrayList<>(promptBuilder.build(ctx, conversation, orderedRecent, openActions,
                ctx.getPageContext()));
    }

    private boolean checkRunGuard(AgentRunContext ctx, Long runId) {
        if (!checkRunAlive(ctx, runId)) {
            return false;
        }
        if (ctx.getStep() >= properties.getMaxSteps()) {
            terminalizer.fail(runId, ErrorCode.AGENT_RUN_STEP_LIMIT, "助手本次处理步骤已达上限");
            return false;
        }
        return true;
    }

    private boolean checkRunAlive(AgentRunContext ctx, Long runId) {
        AgentRun before = runMapper.selectById(runId);
        if (before == null || !AgentRunStatus.RUNNING.name().equals(before.getStatus())) {
            return false;
        }
        if (Boolean.TRUE.equals(before.getCancelRequested())) {
            runFinisher.cancel(runId);
            return false;
        }
        if (!LocalDateTime.now(clock).isBefore(ctx.getDeadline())) {
            terminalizer.fail(runId, ErrorCode.AGENT_RUN_TIMEOUT, "助手本次处理超时，请重新发送消息");
            return false;
        }
        return true;
    }

    private AgentModelResponse callModelWithQuota(AgentRunContext ctx, Long runId, AgentModelRequest request,
                                                  int estimatedPrompt) {
        AgentQuotaService.TokenReservation reservation;
        try {
            reservation = quotaService.reserveModelCall(ctx.getTeacherId(), runId,
                    estimatedPrompt, properties.getMaxOutputTokens());
        } catch (BizException e) {
            persistRouteOnEarlyExit(runId, ctx);
            ErrorCode code = e.getErrorCode() == null ? ErrorCode.AGENT_QUOTA_EXCEEDED : e.getErrorCode();
            terminalizer.fail(runId, code, e.getMessage());
            return null;
        }

        AgentModelResponse response;
        try {
            response = modelClient.complete(request, delta -> publishDelta(runId, ctx, delta));
        } catch (AgentStreamAbortException e) {
            safeRelease(runId);
            persistRouteOnEarlyExit(runId, ctx);
            AgentRun aborted = runMapper.selectById(runId);
            if (aborted != null && AgentRunStatus.RUNNING.name().equals(aborted.getStatus())) {
                if (Boolean.TRUE.equals(aborted.getCancelRequested())) {
                    runFinisher.cancel(runId);
                } else {
                    terminalizer.fail(runId, ErrorCode.AGENT_RUN_TIMEOUT, "助手本次处理超时，请重新发送消息");
                }
            }
            return null;
        } catch (AgentModelException e) {
            safeRelease(runId);
            persistRouteOnEarlyExit(runId, ctx);
            terminalizer.fail(runId, ErrorCode.AGENT_MODEL_UNAVAILABLE, "助手模型服务暂不可用，请稍后重试");
            return null;
        } catch (RuntimeException e) {
            safeRelease(runId);
            log.warn("模型调用异常 runId={} exception={}", runId, e.getClass().getSimpleName());
            persistRouteOnEarlyExit(runId, ctx);
            terminalizer.fail(runId, ErrorCode.AGENT_MODEL_UNAVAILABLE, "助手模型服务暂不可用，请稍后重试");
            return null;
        }
        if (response == null) {
            safeRelease(runId);
            persistRouteOnEarlyExit(runId, ctx);
            terminalizer.fail(runId, ErrorCode.AGENT_MODEL_UNAVAILABLE, "模型返回内容无法处理");
            return null;
        }
        AgentModelUsage usage = response.usage() != null
                ? response.usage().normalized() : estimatedUsage(estimatedPrompt, response);
        try {
            quotaService.settleModelCall(runId, reservation, usage);
        } catch (BizException e) {
            persistRouteOnEarlyExit(runId, ctx);
            terminalizer.fail(runId, e.getErrorCode() == null ? ErrorCode.INTERNAL_ERROR : e.getErrorCode(),
                    e.getMessage());
            return null;
        } catch (RuntimeException e) {
            persistRouteOnEarlyExit(runId, ctx);
            terminalizer.fail(runId, ErrorCode.INTERNAL_ERROR, "助手运行用量结算失败");
            return null;
        }
        return response;
    }

    private ToolBatch executeToolCalls(AgentRunContext ctx, Long runId, List<AgentModelToolCall> calls) {
        List<AgentModelToolCall> executedCalls = new ArrayList<>();
        List<ToolOutcome> outcomes = new ArrayList<>();
        boolean writeFailed = false;
        Map<String, ?> clarifyArguments = null;
        for (AgentModelToolCall call : calls) {
            AgentRun mid = runMapper.selectById(runId);
            if (mid == null || !AgentRunStatus.RUNNING.name().equals(mid.getStatus())) {
                return ToolBatch.terminatedBefore();
            }
            if (Boolean.TRUE.equals(mid.getCancelRequested())) {
                runFinisher.cancel(runId);
                return ToolBatch.terminatedBefore();
            }
            if (!LocalDateTime.now(clock).isBefore(ctx.getDeadline())) {
                terminalizer.fail(runId, ErrorCode.AGENT_RUN_TIMEOUT, "助手本次处理超时，请重新发送消息");
                return ToolBatch.terminatedBefore();
            }
            if (ctx.getToolCalls() >= properties.getMaxToolCallsPerRun()) {
                terminalizer.fail(runId, ErrorCode.AGENT_RUN_STEP_LIMIT, "助手本次工具调用次数已达上限");
                return ToolBatch.terminatedBefore();
            }
            JsonNode arguments;
            try {
                arguments = call.argumentsJson() == null ? objectMapper.createObjectNode()
                        : objectMapper.readTree(call.argumentsJson());
            } catch (Exception e) {
                arguments = null;
            }
            if (arguments == null || !arguments.isObject()) {
                terminalizer.fail(runId, ErrorCode.AGENT_MODEL_UNAVAILABLE, "模型返回内容无法处理");
                return ToolBatch.terminatedBefore();
            }
            ToolOutcome outcome;
            try {
                outcome = toolExecutor.execute(buildToolContext(ctx),
                        new ToolCall(null, call.id(), call.name(), arguments));
            } catch (RuntimeException e) {
                log.warn("工具执行异常 runId={} exception={}", runId, e.getClass().getSimpleName());
                terminalizer.fail(runId, ErrorCode.INTERNAL_ERROR, "助手工具执行失败，请稍后重试");
                return ToolBatch.terminatedBefore();
            }
            ctx.setToolCalls(ctx.getToolCalls() + 1);
            executedCalls.add(call);
            outcomes.add(outcome);
            if (outcome.sensitive()) {
                ctx.setSensitiveDataSent(true);
            }
            if (outcome.clarify() != null) {
                ctx.setPendingClarify(outcome.clarify());
                clarifyArguments = objectMapper.convertValue(arguments, Map.class);
            }
            AgentTool tool = toolRegistry.find(call.name()).orElse(null);
            if (tool != null && tool.type() != ToolType.READ_ONLY) {
                ctx.setWriteLocked(true);
                if (outcome.ok()) {
                    publishPreparedAction(ctx, runId, tool, outcome);
                    return ToolBatch.terminatedBefore();
                }
                // 写准备/引导校验失败：本轮最多再做一次无工具的文本解释，不得再次调用写工具
                writeFailed = true;
                break;
            }
        }
        return new ToolBatch(false, writeFailed, executedCalls, outcomes, clarifyArguments);
    }

    private void publishPreparedAction(AgentRunContext ctx, Long runId, AgentTool tool, ToolOutcome outcome) {
        Long actionId = extractActionId(outcome.data());
        if (actionId == null) {
            terminalizer.fail(runId, ErrorCode.AGENT_MODEL_UNAVAILABLE, "模型返回内容无法处理");
            return;
        }
        AgentActionVO action = actionService.getOwnedVO(ctx.getTeacherId(), actionId);
        if (action == null) {
            terminalizer.fail(runId, ErrorCode.INTERNAL_ERROR, "助手动作生成失败，请稍后重试");
            return;
        }
        publishActionEvent(action);
        if (tool.type() == ToolType.PREPARE) {
            runFinisher.waitForConfirmation(runId, actionId);
        } else {
            runFinisher.completeWithoutMessage(runId, actionId);
        }
    }

    private record ToolBatch(boolean terminated, boolean writeFailed, List<AgentModelToolCall> executedCalls,
                             List<ToolOutcome> outcomes, Map<String, ?> clarifyArguments) {
        static ToolBatch terminatedBefore() {
            return new ToolBatch(true, false, List.of(), List.of(), null);
        }
    }

    /** 流式增量安全点：检查取消/总时限后持久化并发布 message.delta，顺序与既有事件共用 seq。 */
    private void publishDelta(Long runId, AgentRunContext ctx, String delta) {
        if (delta == null || delta.isEmpty()) {
            return;
        }
        AgentRun current = runMapper.selectById(runId);
        if (current == null || !AgentRunStatus.RUNNING.name().equals(current.getStatus())
                || Boolean.TRUE.equals(current.getCancelRequested())
                || !LocalDateTime.now(clock).isBefore(ctx.getDeadline())) {
            throw new AgentStreamAbortException();
        }
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("delta", delta);
        eventService.append(runId, "message.delta", payload);
    }

    private AgentToolContext buildToolContext(AgentRunContext ctx) {
        AgentToolRouteDecision decision = ctx.getToolRouteDecision();
        Set<String> allowedToolNames = decision == null ? null : Set.copyOf(decision.toolNames());
        return AgentToolContext.builder()
                .runId(ctx.getRunId())
                .conversationId(ctx.getConversationId())
                .teacherId(ctx.getTeacherId())
                .area(ctx.getArea())
                .today(ctx.getToday())
                .now(LocalDateTime.now(clock))
                .step(ctx.getStep())
                .pageContext(ctx.getPageContext())
                .activeCandidates(ctx.getActiveCandidates())
                .allowedToolNames(allowedToolNames)
                .build();
    }

    /**
     * 当次模型调用路由决策：writeLocked → 无工具解释；首步用选择器 initial；后续复用当前决策
     * （补发已替换 ctx.toolRouteDecision）；复用时按当前调用步数刷新 step 以保持日志口径。
     */
    private AgentToolRouteDecision resolveRouteDecision(AgentRunContext ctx, int callStep, boolean explainOnly,
                                                        String userMessageContent) {
        if (explainOnly) {
            return routeSelector.explainOnly(callStep);
        }
        AgentToolRouteDecision cached = ctx.getToolRouteDecision();
        if (cached == null) {
            return routeSelector.initial(ctx.getArea(), ctx.getPageContext(), userMessageContent, callStep);
        }
        if (cached.step() == callStep) {
            return cached;
        }
        return new AgentToolRouteDecision(callStep, cached.stage(), cached.mode(), cached.groups(),
                cached.toolNames(), cached.reason());
    }

    /**
     * 补发前置预算（§4.4）：下一步仍满足循环头的步数上限、运行时限（未过 deadline）与运行级工具调用预算。
     * 取消请求由循环头校验；任一不满足时不评估补发（不递增 routeExpansions、不追加消息、不改写决策）。
     */
    private boolean withinExpansionBudget(AgentRunContext ctx) {
        if (ctx.getStep() >= properties.getMaxSteps()) {
            return false;
        }
        if (!LocalDateTime.now(clock).isBefore(ctx.getDeadline())) {
            return false;
        }
        return ctx.getToolCalls() < properties.getMaxToolCallsPerRun();
    }

    /** 触发 A：模型无工具调用且文本含拒答线索时尝试补发；仅在 selective、未 writeLocked、预算允许下生效。 */
    private boolean maybeExpandAfterText(AgentRunContext ctx, String userMessageContent, String assistantText) {
        if (!withinExpansionBudget(ctx) || ctx.isWriteLocked()) {
            return false;
        }
        AgentToolRouteDecision current = ctx.getToolRouteDecision();
        if (current == null) {
            return false;
        }
        int nextStep = ctx.getStep() + 1;
        Optional<AgentToolRouteDecision> expanded = routeSelector.expandAfterText(current, nextStep,
                ctx.getRouteExpansions(), ctx.getArea(), ctx.getPageContext(), userMessageContent, assistantText);
        if (expanded.isEmpty()) {
            return false;
        }
        ctx.setToolRouteDecision(expanded.get());
        ctx.setRouteExpansions(ctx.getRouteExpansions() + 1);
        return true;
    }

    /** 触发 B：本轮只读工具结果命中未覆盖业务域时尝试补发；仅在 selective、未 writeLocked、预算允许下生效。 */
    private boolean maybeExpandAfterReadResults(AgentRunContext ctx, String userMessageContent,
                                                List<ToolOutcome> outcomes) {
        if (!withinExpansionBudget(ctx) || ctx.isWriteLocked()) {
            return false;
        }
        AgentToolRouteDecision current = ctx.getToolRouteDecision();
        if (current == null) {
            return false;
        }
        int nextStep = ctx.getStep() + 1;
        Optional<AgentToolRouteDecision> expanded = routeSelector.expandAfterReadResults(current, nextStep,
                ctx.getRouteExpansions(), ctx.getArea(), ctx.getPageContext(), userMessageContent, outcomes);
        if (expanded.isEmpty()) {
            return false;
        }
        ctx.setToolRouteDecision(expanded.get());
        ctx.setRouteExpansions(ctx.getRouteExpansions() + 1);
        return true;
    }

    /** 本轮已执行调用非空、全部为 READ_ONLY 且无失败结果。 */
    private boolean isReadOnlySuccess(List<AgentModelToolCall> executedCalls, List<ToolOutcome> outcomes) {
        if (executedCalls == null || executedCalls.isEmpty() || outcomes == null || outcomes.isEmpty()) {
            return false;
        }
        for (AgentModelToolCall call : executedCalls) {
            AgentTool tool = toolRegistry.find(call.name()).orElse(null);
            if (tool == null || tool.type() != ToolType.READ_ONLY) {
                return false;
            }
        }
        for (ToolOutcome outcome : outcomes) {
            if (outcome == null || !outcome.ok()) {
                return false;
            }
        }
        return true;
    }

    /**
     * 已产生决策但未走到 stepCount 合并更新就早退时，仅补写 tool_route_json；
     * 写库失败只告警（只记 runId 与异常类型），不影响 run 状态与错误码。
     */
    private void persistRouteOnEarlyExit(Long runId, AgentRunContext ctx) {
        if (runId == null || ctx == null || ctx.getToolRouteDecision() == null) {
            return;
        }
        try {
            runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                    .eq(AgentRun::getId, runId)
                    .set(AgentRun::getToolRouteJson, routeJournal.currentJson(ctx)));
        } catch (RuntimeException e) {
            log.warn("工具路由记录补写失败 runId={} exception={}", runId, e.getClass().getSimpleName());
        }
    }

    @SuppressWarnings("unchecked")
    private List<AgentModelToolSpec> buildToolSpecs(List<String> toolNames) {
        List<AgentModelToolSpec> specs = new ArrayList<>();
        if (toolNames == null) {
            return specs;
        }
        for (String name : toolNames) {
            AgentTool tool = toolRegistry.find(name).orElse(null);
            if (tool == null) {
                continue;
            }
            Map<String, Object> parameters = tool.inputSchema() == null ? Map.of()
                    : objectMapper.convertValue(tool.inputSchema(), Map.class);
            specs.add(new AgentModelToolSpec(tool.name(), tool.description(), parameters));
        }
        return specs;
    }

    private AgentModelMessage toolMessage(AgentModelToolCall call, ToolOutcome outcome) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("ok", outcome.ok());
        if (outcome.data() == null) {
            node.putNull("data");
        } else {
            node.set("data", outcome.data());
        }
        if (outcome.error() == null) {
            node.putNull("error");
        } else {
            ObjectNode error = node.putObject("error");
            error.put("code", outcome.error().code() == null ? null : outcome.error().code().name());
            error.put("message", outcome.error().message());
        }
        node.put("truncated", outcome.truncated());
        if (outcome.total() == null) {
            node.putNull("total");
        } else {
            node.put("total", outcome.total());
        }
        node.put("notice", outcome.notice());
        if (outcome.clarify() != null) {
            node.set("clarify", objectMapper.valueToTree(outcome.clarify()));
        }
        String text = node.toString();
        int maxChars = Math.max(256, properties.getToolResultMaxChars());
        if (text.length() > maxChars) {
            ObjectNode fallback = objectMapper.createObjectNode();
            fallback.put("ok", outcome.ok());
            fallback.put("truncated", true);
            fallback.put("total", outcome.total() == null ? null : outcome.total());
            fallback.put("notice", "工具结果超过长度上限，已截断；请缩小查询范围或减少返回条数");
            if (outcome.error() != null) {
                ObjectNode error = fallback.putObject("error");
                error.put("code", outcome.error().code() == null ? null : outcome.error().code().name());
                error.put("message", outcome.error().message());
            }
            text = fallback.toString();
        }
        return AgentModelMessage.tool(call.id(), call.name(), text);
    }

    private void completeText(AgentRunContext ctx, String content) {
        completeText(ctx, content, null);
    }

    private void completeText(AgentRunContext ctx, String content, Map<String, ?> clarifyToolArguments) {
        ObjectNode meta = null;
        ClarifyCandidateBlock clarify = ctx.getPendingClarify();
        if (clarify != null) {
            meta = objectMapper.createObjectNode();
            ObjectNode block = meta.putObject("clarification");
            block.put("sourceTool", clarify.sourceTool());
            block.put("queryFingerprint", clarify.queryFingerprint());
            // 澄清候选生命周期字段（§5.1）：写入当前东八区时间、触发轮次与话题分组；0/异常时 turnIndex 写 null。
            Integer turnIndex = ctx.getUserTurnIndex() > 0 ? ctx.getUserTurnIndex() : null;
            String topicGroup = AgentClarificationMetaCodec.topicGroupOf(clarify, toolRegistry);
            AgentClarificationMetaCodec.writeLifecycle(block, LocalDateTime.now(clock), turnIndex, topicGroup);
            // 选择模式（§1.2）：按来源只读工具入参特征判定，仅写入 meta，不进入模型提示。
            String selectionMode = AgentClarificationMetaCodec.selectionModeOf(clarify,
                    clarifyToolArguments, toolRegistry);
            if (selectionMode != null) {
                block.put(AgentClarificationMetaCodec.F_SELECTION_MODE, selectionMode);
            }
            ArrayNode candidates = block.putArray("candidates");
            for (ClarifyCandidate candidate : clarify.candidates()) {
                ObjectNode c = candidates.addObject();
                c.put("type", candidate.type());
                c.put("id", candidate.id());
                c.put("label", candidate.label());
                if (candidate.hint() == null) {
                    c.putNull("hint");
                } else {
                    c.put("hint", candidate.hint());
                }
            }
        }
        if (meta != null || ctx.isSensitiveDataSent()) {
            meta = privacyMetaPolicy.apply(meta, ctx.isSensitiveDataSent());
        }
        runFinisher.completeWithMessage(ctx.getRunId(), content, meta == null ? null : meta.toString());
    }

    private void publishActionEvent(AgentActionVO action) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("actionId", action.getId());
        payload.put("kind", action.getKind());
        payload.put("kindLabel", action.getKindLabel());
        payload.put("mode", action.getMode());
        payload.put("status", action.getStatus());
        payload.put("targetType", action.getTargetType());
        if (action.getTargetId() == null) {
            payload.putNull("targetId");
        } else {
            payload.put("targetId", action.getTargetId());
        }
        if (action.getPreview() == null) {
            payload.putNull("preview");
        } else {
            payload.set("preview", objectMapper.valueToTree(action.getPreview()));
        }
        if ("GUIDED".equals(action.getMode())) {
            eventService.append(action.getRunId(), "guided.proposed", payload);
            return;
        }
        payload.put("revision", action.getRevision());
        payload.put("impactDigest", action.getImpactDigest());
        if (action.getExpiresAt() == null) {
            payload.putNull("expiresAt");
        } else {
            payload.put("expiresAt", action.getExpiresAt().format(TIME_FORMAT));
        }
        eventService.append(action.getRunId(), "action.proposed", payload);
    }

    private Long extractActionId(JsonNode data) {
        if (data == null || !data.isObject()) {
            return null;
        }
        JsonNode id = data.get("id");
        if ((id == null || id.isNull()) && data.has("actionId")) {
            id = data.get("actionId");
        }
        if (id != null && id.isIntegralNumber() && id.asLong() > 0) {
            return id.asLong();
        }
        return null;
    }

    private AgentModelUsage estimatedUsage(int estimatedPrompt, AgentModelResponse response) {
        int completion = AgentTokenEstimator.estimate(response.content())
                + AgentTokenEstimator.estimate(response.toolCalls());
        return new AgentModelUsage(estimatedPrompt, completion, estimatedPrompt + completion).normalized();
    }

    private void safeRelease(Long runId) {
        try {
            quotaService.releaseReservation(runId);
        } catch (RuntimeException e) {
            log.warn("释放模型预留失败 runId={}", runId);
        }
    }
}
