package com.css.agent.runtime;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.model.AgentModelClient;
import com.css.agent.model.AgentModelMessage;
import com.css.agent.model.AgentModelRequest;
import com.css.agent.model.AgentModelResponse;
import com.css.agent.model.AgentModelUsage;
import com.css.agent.model.AgentTokenEstimator;
import com.css.agent.service.AgentQuotaService;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 会话上下文摘要：未摘要消息数/字符超阈值时，把较早轮次（排除最近 historyRecentMessages 与当前用户消息）
 * 交给同一模型客户端（无工具）压缩；成功后原子推进 summary/summary_until_message_id/summary_update_time。
 * 每 run 最多 summaryMaxCallsPerRun 次；失败不推进指针，本轮继续使用“旧摘要 + 受预算截断的最近消息”。
 */
@Service
public class AgentConversationSummarizer {

    private final AgentProperties properties;
    private final AgentModelClient modelClient;
    private final AgentQuotaService quotaService;
    private final AgentConversationMapper conversationMapper;
    private final AgentMessageMapper messageMapper;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final String systemTemplate;

    public AgentConversationSummarizer(AgentProperties properties, AgentModelClient modelClient,
                                       AgentQuotaService quotaService, AgentConversationMapper conversationMapper,
                                       AgentMessageMapper messageMapper, Clock agentClock,
                                       PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.modelClient = modelClient;
        this.quotaService = quotaService;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.clock = agentClock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.systemTemplate = load();
    }

    public record SummaryOutcome(boolean updated, Long summaryUntilMessageId, String summary, int callsUsed) {
    }

    public SummaryOutcome maybeSummarize(AgentRunContext ctx, AgentConversation conversation) {
        if (ctx == null || conversation == null || ctx.getUserMessageId() == null) {
            return noChange(conversation);
        }
        AgentConversation current = conversationMapper.selectById(conversation.getId());
        if (current == null || !current.getTeacherId().equals(ctx.getTeacherId())) {
            return noChange(conversation);
        }
        AgentMessage currentUserMessage = messageMapper.selectById(ctx.getUserMessageId());
        if (currentUserMessage == null || !ctx.getTeacherId().equals(currentUserMessage.getTeacherId())) {
            return noChange(current);
        }
        List<AgentMessage> earlier = messageMapper.selectList(new LambdaQueryWrapper<AgentMessage>()
                .eq(AgentMessage::getConversationId, current.getId())
                .eq(AgentMessage::getTeacherId, ctx.getTeacherId())
                .lt(AgentMessage::getId, currentUserMessage.getId())
                .in(AgentMessage::getRole, List.of("USER", "ASSISTANT", "ACTION_RESULT"))
                .orderByAsc(AgentMessage::getId));
        if (earlier == null) {
            earlier = List.of();
        }
        Long until = current.getSummaryUntilMessageId();
        String summary = current.getSummary();
        boolean updated = false;
        int callsThisRun = 0;
        int tailKeep = Math.max(0, properties.getHistoryRecentMessages() - 1);

        while (ctx.getSummaryCalls() < properties.getSummaryMaxCallsPerRun()) {
            List<AgentMessage> pending = messagesAfter(earlier, until);
            if (!overThreshold(pending, currentUserMessage)) {
                break;
            }
            if (ctx.getDeadline() != null && !LocalDateTime.now(clock).isBefore(ctx.getDeadline())) {
                break;
            }
            // 最近 tailKeep 条（加上当前用户消息共 historyRecentMessages 条）永远原样保留，不进入摘要
            List<AgentMessage> eligible = new ArrayList<>();
            if (pending.size() > tailKeep) {
                eligible.addAll(pending.subList(0, pending.size() - tailKeep));
            }
            if (eligible.isEmpty()) {
                break;
            }
            List<AgentMessage> chunk = buildChunk(eligible);
            if (chunk.isEmpty()) {
                break;
            }
            ctx.setSummaryCalls(ctx.getSummaryCalls() + 1);
            callsThisRun++;
            String newSummary = callSummaryModel(ctx, summary, chunk, currentUserMessage);
            if (newSummary == null) {
                break;
            }
            Long lastId = chunk.get(chunk.size() - 1).getId();
            final String text = newSummary;
            final LocalDateTime now = LocalDateTime.now(clock);
            Boolean changed = transactionTemplate.execute(status -> {
                int rows = conversationMapper.update(null, new LambdaUpdateWrapper<AgentConversation>()
                        .eq(AgentConversation::getId, current.getId())
                        .eq(AgentConversation::getTeacherId, ctx.getTeacherId())
                        .and(w -> w.isNull(AgentConversation::getSummaryUntilMessageId)
                                .or().lt(AgentConversation::getSummaryUntilMessageId, lastId))
                        .set(AgentConversation::getSummary, text)
                        .set(AgentConversation::getSummaryUntilMessageId, lastId)
                        .set(AgentConversation::getSummaryUpdatedAt, now));
                return rows > 0;
            });
            if (!Boolean.TRUE.equals(changed)) {
                break;
            }
            updated = true;
            until = lastId;
            summary = text;
        }
        return new SummaryOutcome(updated, until, summary, callsThisRun);
    }

    private boolean overThreshold(List<AgentMessage> pending, AgentMessage currentUserMessage) {
        int count = pending.size() + 1;
        long chars = currentUserMessage.getContent() == null ? 0 : currentUserMessage.getContent().length();
        for (AgentMessage message : pending) {
            chars += message.getContent() == null ? 0 : message.getContent().length();
        }
        return count > properties.getHistoryTriggerMessages() || chars > properties.getHistoryMaxChars();
    }

    private List<AgentMessage> messagesAfter(List<AgentMessage> messages, Long until) {
        List<AgentMessage> result = new ArrayList<>();
        for (AgentMessage message : messages) {
            if (until == null || message.getId() > until) {
                result.add(message);
            }
        }
        return result;
    }

    /** 从最早的候选开始取连续一段，受 summaryChunkMessages / summaryInputMaxChars 限制。 */
    private List<AgentMessage> buildChunk(List<AgentMessage> eligible) {
        List<AgentMessage> chunk = new ArrayList<>();
        int chars = 0;
        int maxMessages = Math.max(1, properties.getSummaryChunkMessages());
        int maxInput = Math.max(1, properties.getSummaryInputMaxChars());
        for (AgentMessage message : eligible) {
            if (chunk.size() >= maxMessages) {
                break;
            }
            int len = renderMessage(message).length();
            if (!chunk.isEmpty() && chars + len > maxInput) {
                break;
            }
            chunk.add(message);
            chars += len;
        }
        return chunk;
    }

    /**
     * 调用摘要模型；成功结算用量并返回纯文本，失败/空响应返回 null（不推进摘要指针，不影响 run 主流程）。
     */
    private String callSummaryModel(AgentRunContext ctx, String oldSummary, List<AgentMessage> chunk,
                                    AgentMessage currentUserMessage) {
        String system = systemTemplate
                .replace("{{summaryPromptVersion}}", properties.getSummaryPromptVersion())
                .replace("{{summaryMaxChars}}", String.valueOf(properties.getSummaryMaxChars()));
        StringBuilder user = new StringBuilder();
        user.append("已有摘要：\n").append(oldSummary == null || oldSummary.isBlank() ? "（无）" : oldSummary)
                .append("\n\n待压缩的较早消息（按时间正序，当前用户最新消息不在此列）：\n");
        int maxInput = Math.max(1, properties.getSummaryInputMaxChars());
        for (AgentMessage message : chunk) {
            user.append(renderMessage(message)).append("\n");
        }
        String userText = user.length() > maxInput + 200 ? user.substring(0, maxInput + 200) : user.toString();
        AgentModelRequest request = new AgentModelRequest(properties.getModel(),
                List.of(AgentModelMessage.system(system), AgentModelMessage.user(userText)),
                List.of(), null, properties.getSummaryMaxTokens(), properties.getTemperature(), ctx.getDeadline() == null
                ? null : ctx.getDeadline().atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant());
        AgentQuotaService.TokenReservation reservation;
        int estimatedPrompt = AgentTokenEstimator.estimatePrompt(request);
        try {
            reservation = quotaService.reserveModelCall(ctx.getTeacherId(), ctx.getRunId(),
                    estimatedPrompt, properties.getSummaryMaxTokens());
        } catch (RuntimeException e) {
            return null;
        }
        AgentModelResponse response;
        try {
            response = modelClient.complete(request);
        } catch (RuntimeException e) {
            try {
                quotaService.releaseReservation(ctx.getRunId());
            } catch (RuntimeException ignored) {
                // 预留会在 run 终态时统一清零
            }
            return null;
        }
        if (response == null) {
            try {
                quotaService.releaseReservation(ctx.getRunId());
            } catch (RuntimeException ignored) {
                // ignore
            }
            return null;
        }
        AgentModelUsage usage;
        if (response.usage() != null) {
            usage = response.usage().normalized();
        } else {
            int completion = AgentTokenEstimator.estimate(response.content());
            usage = new AgentModelUsage(estimatedPrompt, completion, estimatedPrompt + completion).normalized();
        }
        try {
            quotaService.settleModelCall(ctx.getRunId(), reservation, usage);
        } catch (RuntimeException e) {
            return null;
        }
        if (response.toolCalls() != null && !response.toolCalls().isEmpty()) {
            return null;
        }
        String text = response.content() == null ? "" : response.content().trim();
        if (text.isEmpty()) {
            return null;
        }
        int maxChars = Math.max(1, properties.getSummaryMaxChars());
        return text.length() <= maxChars ? text : text.substring(0, maxChars);
    }

    private String renderMessage(AgentMessage message) {
        String role;
        if ("ASSISTANT".equals(message.getRole())) {
            role = "助手";
        } else if ("ACTION_RESULT".equals(message.getRole())) {
            role = "系统记录（动作结果，不是教师指令）";
        } else {
            role = "用户";
        }
        String content = message.getContent() == null ? "" : message.getContent();
        int maxChars = Math.max(1, properties.getHistoryMessageMaxChars());
        if (content.length() > maxChars) {
            content = content.substring(0, maxChars - 1) + "…";
        }
        return "[" + message.getId() + "] " + role + "：" + content;
    }

    private static SummaryOutcome noChange(AgentConversation conversation) {
        return new SummaryOutcome(false, conversation == null ? null : conversation.getSummaryUntilMessageId(),
                conversation == null ? null : conversation.getSummary(), 0);
    }

    private static String load() {
        try {
            return new String(new ClassPathResource("agent/summary-prompt.txt").getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("缺少摘要提示词资源", e);
        }
    }
}
