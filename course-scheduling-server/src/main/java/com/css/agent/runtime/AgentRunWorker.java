package com.css.agent.runtime;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.agent.config.AgentProperties;
import com.css.agent.context.AgentClarificationContext;
import com.css.agent.context.AgentClarificationLoader;
import com.css.agent.context.AgentPageContext;
import com.css.agent.entity.AgentMessage;
import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.policy.AgentArea;
import com.css.common.security.SourceClientContext;
import com.css.common.trace.TraceContext;
import com.css.common.web.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;

/**
 * 运行 worker：组装内存上下文，调用运行循环，任何异常都收尾为 FAILED；最后关闭 SSE 并释放容量许可。
 * 不保留/不重放模型输入；finally 清理 TraceContext 与 SourceClientContext。
 */
@Component
public class AgentRunWorker {

    private static final Logger log = LoggerFactory.getLogger(AgentRunWorker.class);

    private final AgentProperties properties;
    private final AgentRunMapper runMapper;
    private final AgentMessageMapper messageMapper;
    private final AgentClarificationLoader clarificationLoader;
    private final AgentRunLoop runLoop;
    private final AgentRunTerminalizer terminalizer;
    private final AgentEventStreamService eventStreamService;
    private final AgentRunCapacityLimiter capacityLimiter;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AgentRunWorker(AgentProperties properties, AgentRunMapper runMapper, AgentMessageMapper messageMapper,
                          AgentClarificationLoader clarificationLoader, AgentRunLoop runLoop,
                          AgentRunTerminalizer terminalizer, AgentEventStreamService eventStreamService,
                          AgentRunCapacityLimiter capacityLimiter, ObjectMapper objectMapper, Clock agentClock) {
        this.properties = properties;
        this.runMapper = runMapper;
        this.messageMapper = messageMapper;
        this.clarificationLoader = clarificationLoader;
        this.runLoop = runLoop;
        this.terminalizer = terminalizer;
        this.eventStreamService = eventStreamService;
        this.capacityLimiter = capacityLimiter;
        this.objectMapper = objectMapper;
        this.clock = agentClock;
    }

    public void run(Long runId) {
        try {
            AgentRun run = runMapper.selectById(runId);
            if (run == null || !AgentRunStatus.RUNNING.name().equals(run.getStatus())) {
                return;
            }
            AgentMessage userMessage = messageMapper.selectOne(new LambdaQueryWrapper<AgentMessage>()
                    .eq(AgentMessage::getRunId, runId)
                    .eq(AgentMessage::getRole, "USER")
                    .last("LIMIT 1"));
            // 先解析页面上下文并统计当前用户轮次（计数异常返回 null → 记为 0，写 meta 时 turnIndex 写 null，不阻断本轮运行），再按新签名加载澄清候选。
            AgentPageContext pageContext = parseContext(run.getContextJson());
            Long userMessageId = userMessage == null ? null : userMessage.getId();
            Integer countedUserTurns = clarificationLoader.countUserTurnsOrNull(
                    run.getConversationId(), run.getTeacherId(), userMessageId);
            int userTurnIndex = countedUserTurns == null ? 0 : countedUserTurns;
            AgentClarificationContext clarification = clarificationLoader.loadBefore(
                    run.getConversationId(), run.getTeacherId(),
                    userMessage == null ? null : userMessage.getContent(), pageContext, userMessageId);
            LocalDateTime startedAt = run.getStartedAt() == null ? LocalDateTime.now(clock) : run.getStartedAt();
            AgentRunContext ctx = AgentRunContext.builder()
                    .runId(run.getId())
                    .conversationId(run.getConversationId())
                    .teacherId(run.getTeacherId())
                    .userMessageId(userMessageId)
                    .area(AgentArea.fromCode(run.getArea()))
                    .today(LocalDate.now(clock))
                    .deadline(startedAt.plusSeconds(properties.getMaxRunSeconds()))
                    .step(0)
                    .toolCalls(0)
                    .writeLocked(false)
                    .sensitiveDataSent(false)
                    .summaryCalls(0)
                    .activeCandidates(clarification.candidates())
                    .pageContext(pageContext)
                    .routeExpansions(0)
                    .userTurnIndex(userTurnIndex)
                    .routeEntries(new ArrayList<>())
                    .build();
            runLoop.execute(ctx);
        } catch (Throwable error) {
            log.warn("助手运行异常 runId={} exception={}", runId, error.getClass().getSimpleName());
            try {
                terminalizer.fail(runId, ErrorCode.INTERNAL_ERROR, "助手运行发生内部错误，请稍后重试");
            } catch (Throwable ignored) {
                log.warn("助手运行异常收尾失败 runId={}", runId);
            }
        } finally {
            try {
                eventStreamService.closeRun(runId);
            } catch (Throwable ignored) {
                // ignore
            }
            TraceContext.clear();
            SourceClientContext.clear();
            capacityLimiter.release();
        }
    }

    private AgentPageContext parseContext(String contextJson) {
        if (contextJson == null || contextJson.isBlank()) {
            return AgentPageContext.empty();
        }
        try {
            AgentPageContext context = objectMapper.readValue(contextJson, AgentPageContext.class);
            return context == null ? AgentPageContext.empty() : context;
        } catch (Exception e) {
            return AgentPageContext.empty();
        }
    }
}
