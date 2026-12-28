package com.css.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentAction;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.entity.AgentRun;
import com.css.agent.entity.AgentRunEvent;
import com.css.agent.entity.AgentToolCall;
import com.css.agent.mapper.AgentActionMapper;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.mapper.AgentRunEventMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.mapper.AgentToolCallMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 助手数据保留清理（每日 03:20 Asia/Shanghai）：
 * 到期的会话正文/摘要、消息正文/meta、运行 context/error_message、事件、工具明细、
 * 已终态动作的 payload/preview/result 原文被清空/删除；保留会话/消息/运行/动作最小审计行、
 * 业务表与 operation_log。绝不清理仍为 PROPOSED 的动作原文。
 * <p>未启用助手时定时入口直接返回；测试可注入 Clock 并直接调用 {@link #purge(LocalDateTime)}。</p>
 */
@Component
public class AgentRetentionJob {

    private final AgentProperties properties;
    private final AgentConversationMapper conversationMapper;
    private final AgentMessageMapper messageMapper;
    private final AgentRunMapper runMapper;
    private final AgentRunEventMapper eventMapper;
    private final AgentToolCallMapper toolCallMapper;
    private final AgentActionMapper actionMapper;
    private final Clock clock;

    public AgentRetentionJob(AgentProperties properties, AgentConversationMapper conversationMapper,
                             AgentMessageMapper messageMapper, AgentRunMapper runMapper,
                             AgentRunEventMapper eventMapper, AgentToolCallMapper toolCallMapper,
                             AgentActionMapper actionMapper, Clock agentClock) {
        this.properties = properties;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.runMapper = runMapper;
        this.eventMapper = eventMapper;
        this.toolCallMapper = toolCallMapper;
        this.actionMapper = actionMapper;
        this.clock = agentClock;
    }

    public record PurgeResult(int conversations, int messages, int runs, int events, int toolCalls, int actions) {
    }

    @Scheduled(cron = "0 20 3 * * *", zone = "Asia/Shanghai")
    public void scheduledPurge() {
        if (!properties.isEnabled()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        purge(now.minusDays(properties.getRetentionDays()));
    }

    /**
     * 按 cutoff 清理（会话 update_time < cutoff 且未清理；run create_time < cutoff 且非 RUNNING）。
     * 仅触碰 agent_* 表；重复执行幂等（已清理的行不会再次变化）。
     */
    public PurgeResult purge(LocalDateTime cutoff) {
        if (cutoff == null) {
            cutoff = LocalDateTime.now(clock).minusDays(properties.getRetentionDays());
        }
        LocalDateTime now = LocalDateTime.now(clock);

        int conversations = 0;
        int messages = 0;
        int runs = 0;
        int events = 0;
        int toolCalls = 0;
        int actions = 0;

        // 1. 到期会话：清空 title/summary/摘要指针，保留 id/teacher/area/时间戳；置 purged_at。
        List<AgentConversation> expiredConversations = conversationMapper.selectList(
                new LambdaQueryWrapper<AgentConversation>()
                        .select(AgentConversation::getId)
                        .isNull(AgentConversation::getPurgedAt)
                        .lt(AgentConversation::getUpdatedAt, cutoff));
        if (expiredConversations != null && !expiredConversations.isEmpty()) {
            List<Long> ids = new ArrayList<>();
            for (AgentConversation c : expiredConversations) {
                ids.add(c.getId());
            }
            conversations = conversationMapper.update(null, new LambdaUpdateWrapper<AgentConversation>()
                    .in(AgentConversation::getId, ids)
                    .isNull(AgentConversation::getPurgedAt)
                    .set(AgentConversation::getTitle, "")
                    .set(AgentConversation::getSummary, null)
                    .set(AgentConversation::getSummaryUntilMessageId, null)
                    .set(AgentConversation::getSummaryUpdatedAt, null)
                    .set(AgentConversation::getPurgedAt, now));
            // 该会话的所有消息（含最近消息）：正文与 meta 清空，保留最小元数据。
            messages += clearMessages(new LambdaUpdateWrapper<AgentMessage>()
                    .in(AgentMessage::getConversationId, ids));
        }

        // 2. 到期且非 RUNNING 的 run（含 WAITING_CONFIRMATION/业务终态）。
        List<AgentRun> expiredRuns = runMapper.selectList(new LambdaQueryWrapper<AgentRun>()
                .select(AgentRun::getId)
                .ne(AgentRun::getStatus, "RUNNING")
                .lt(AgentRun::getCreatedAt, cutoff));
        if (expiredRuns != null && !expiredRuns.isEmpty()) {
            List<Long> runIds = new ArrayList<>();
            for (AgentRun r : expiredRuns) {
                runIds.add(r.getId());
            }
            runs = runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                    .in(AgentRun::getId, runIds)
                    .ne(AgentRun::getStatus, "RUNNING")
                    .and(w -> w.isNotNull(AgentRun::getContextJson).or()
                            .isNotNull(AgentRun::getErrorMessage))
                    .set(AgentRun::getContextJson, null)
                    .set(AgentRun::getErrorMessage, null));
            // 旧 run 的消息即使在仍活跃的会话里也到期清理（保留行与关联）
            messages += clearMessages(new LambdaUpdateWrapper<AgentMessage>().in(AgentMessage::getRunId, runIds));
            events = eventMapper.delete(new LambdaQueryWrapper<AgentRunEvent>()
                    .in(AgentRunEvent::getRunId, runIds));
            toolCalls = toolCallMapper.delete(new LambdaQueryWrapper<AgentToolCall>()
                    .in(AgentToolCall::getRunId, runIds));
            // 动作：只清空已终态（非 PROPOSED）的原文，保留审计字段与 trace_id 可反查性。
            actions = actionMapper.update(null, new LambdaUpdateWrapper<AgentAction>()
                    .in(AgentAction::getRunId, runIds)
                    .ne(AgentAction::getStatus, "PROPOSED")
                    .and(w -> w.isNotNull(AgentAction::getPayloadJson)
                            .or().isNotNull(AgentAction::getPreviewJson)
                            .or().isNotNull(AgentAction::getResultJson)
                            .or().isNotNull(AgentAction::getErrorMessage))
                    .set(AgentAction::getPayloadJson, null)
                    .set(AgentAction::getPreviewJson, null)
                    .set(AgentAction::getResultJson, null)
                    .set(AgentAction::getErrorMessage, null));
        }
        return new PurgeResult(conversations, messages, runs, events, toolCalls, actions);
    }

    /** 只更新仍含正文/meta 的消息，返回实际变化行数（幂等重跑为 0）。 */
    private int clearMessages(LambdaUpdateWrapper<AgentMessage> wrapper) {
        return messageMapper.update(null, wrapper
                .and(w -> w.ne(AgentMessage::getContent, "").or().isNotNull(AgentMessage::getMetaJson))
                .set(AgentMessage::getContent, "")
                .set(AgentMessage::getMetaJson, null));
    }
}
