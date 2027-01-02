package com.css.agent.runtime;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.entity.AgentMessage;
import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.css.common.lock.TeacherWriteLock;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 运行生成结束的原子落库（教师行锁 → run 行锁，仅 RUNNING 可迁移）：
 * 最终助手消息/运行终态/事件在同一事务；事件提交后发布。WAITING_CONFIRMATION 与动作确认互不回写。
 */
@Component
public class AgentRunFinisher {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AgentRunMapper runMapper;
    private final AgentMessageMapper messageMapper;
    private final TeacherWriteLock teacherWriteLock;
    private final AgentRunEventService eventService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AgentRunFinisher(AgentRunMapper runMapper, AgentMessageMapper messageMapper,
                            TeacherWriteLock teacherWriteLock, AgentRunEventService eventService,
                            ObjectMapper objectMapper, Clock agentClock) {
        this.runMapper = runMapper;
        this.messageMapper = messageMapper;
        this.teacherWriteLock = teacherWriteLock;
        this.eventService = eventService;
        this.objectMapper = objectMapper;
        this.clock = agentClock;
    }

    /**
     * 纯文本最终回答：插入 ASSISTANT 消息、run → COMPLETED、追加 message.completed + run.completed。
     *
     * @return 新消息 ID；run 已非 RUNNING 时返回 null（不写任何东西）
     */
    @Transactional(rollbackFor = Exception.class)
    public Long completeWithMessage(Long runId, String content, String metaJson) {
        AgentRun snapshot = runMapper.selectById(runId);
        if (snapshot == null) {
            return null;
        }
        teacherWriteLock.lock(snapshot.getTeacherId());
        AgentRun run = runMapper.selectForUpdate(runId);
        if (run == null || !AgentRunStatus.RUNNING.name().equals(run.getStatus())) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        AgentMessage message = new AgentMessage();
        message.setConversationId(run.getConversationId());
        message.setRunId(runId);
        message.setTeacherId(run.getTeacherId());
        message.setRole("ASSISTANT");
        message.setContent(content == null ? "" : content);
        message.setMetaJson(metaJson);
        message.setCreatedAt(now);
        messageMapper.insert(message);

        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .eq(AgentRun::getStatus, AgentRunStatus.RUNNING.name())
                .set(AgentRun::getStatus, AgentRunStatus.COMPLETED.name())
                .set(AgentRun::getFinalMessageId, message.getId())
                .set(AgentRun::getErrorCode, null)
                .set(AgentRun::getErrorMessage, null)
                .set(AgentRun::getFinishedAt, now)
                .set(AgentRun::getReservedTokens, 0)
                .set(AgentRun::getUpdatedAt, now));
        run = runMapper.selectById(runId);

        ObjectNode messagePayload = objectMapper.createObjectNode();
        messagePayload.put("messageId", message.getId());
        messagePayload.put("role", "ASSISTANT");
        messagePayload.put("content", message.getContent());
        messagePayload.set("meta", parseMeta(metaJson));
        messagePayload.put("createdAt", now.format(TIME_FORMAT));
        eventService.append(runId, "message.completed", messagePayload);

        ObjectNode completed = objectMapper.createObjectNode();
        completed.put("status", AgentRunStatus.COMPLETED.name());
        completed.put("finishedAt", now.format(TIME_FORMAT));
        completed.put("finalMessageId", message.getId());
        completed.putNull("actionId");
        completed.set("usage", usageNode(run));
        eventService.append(runId, "run.completed", completed);
        return message.getId();
    }

    /** 引导成功：没有最终文本，run → COMPLETED，run.completed.actionId 为引导动作 ID。 */
    @Transactional(rollbackFor = Exception.class)
    public boolean completeWithoutMessage(Long runId, Long actionId) {
        AgentRun snapshot = runMapper.selectById(runId);
        if (snapshot == null) {
            return false;
        }
        teacherWriteLock.lock(snapshot.getTeacherId());
        AgentRun run = runMapper.selectForUpdate(runId);
        if (run == null || !AgentRunStatus.RUNNING.name().equals(run.getStatus())) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .eq(AgentRun::getStatus, AgentRunStatus.RUNNING.name())
                .set(AgentRun::getStatus, AgentRunStatus.COMPLETED.name())
                .set(AgentRun::getErrorCode, null)
                .set(AgentRun::getErrorMessage, null)
                .set(AgentRun::getFinishedAt, now)
                .set(AgentRun::getReservedTokens, 0)
                .set(AgentRun::getUpdatedAt, now));
        run = runMapper.selectById(runId);
        ObjectNode completed = objectMapper.createObjectNode();
        completed.put("status", AgentRunStatus.COMPLETED.name());
        completed.put("finishedAt", now.format(TIME_FORMAT));
        completed.putNull("finalMessageId");
        if (actionId == null) {
            completed.putNull("actionId");
        } else {
            completed.put("actionId", actionId);
        }
        completed.set("usage", usageNode(run));
        eventService.append(runId, "run.completed", completed);
        return true;
    }

    /** 已生成唯一可执行 PROPOSED 动作：run → WAITING_CONFIRMATION（生成阶段静止态）。 */
    @Transactional(rollbackFor = Exception.class)
    public boolean waitForConfirmation(Long runId, Long actionId) {
        AgentRun snapshot = runMapper.selectById(runId);
        if (snapshot == null) {
            return false;
        }
        teacherWriteLock.lock(snapshot.getTeacherId());
        AgentRun run = runMapper.selectForUpdate(runId);
        if (run == null || !AgentRunStatus.RUNNING.name().equals(run.getStatus())) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .eq(AgentRun::getStatus, AgentRunStatus.RUNNING.name())
                .set(AgentRun::getStatus, AgentRunStatus.WAITING_CONFIRMATION.name())
                .set(AgentRun::getErrorCode, null)
                .set(AgentRun::getErrorMessage, null)
                .set(AgentRun::getFinishedAt, now)
                .set(AgentRun::getReservedTokens, 0)
                .set(AgentRun::getUpdatedAt, now));
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("status", AgentRunStatus.WAITING_CONFIRMATION.name());
        payload.put("finishedAt", now.format(TIME_FORMAT));
        if (actionId == null) {
            payload.putNull("actionId");
        } else {
            payload.put("actionId", actionId);
        }
        eventService.append(runId, "run.waiting_confirmation", payload);
        return true;
    }

    /** 安全点取消：run → CANCELLED，不写最终文本、不撤销已有动作，追加 run.cancelled。 */
    @Transactional(rollbackFor = Exception.class)
    public boolean cancel(Long runId) {
        AgentRun snapshot = runMapper.selectById(runId);
        if (snapshot == null) {
            return false;
        }
        teacherWriteLock.lock(snapshot.getTeacherId());
        AgentRun run = runMapper.selectForUpdate(runId);
        if (run == null || !AgentRunStatus.RUNNING.name().equals(run.getStatus())) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .eq(AgentRun::getStatus, AgentRunStatus.RUNNING.name())
                .set(AgentRun::getStatus, AgentRunStatus.CANCELLED.name())
                .set(AgentRun::getErrorCode, null)
                .set(AgentRun::getErrorMessage, null)
                .set(AgentRun::getFinishedAt, now)
                .set(AgentRun::getReservedTokens, 0)
                .set(AgentRun::getUpdatedAt, now));
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("status", AgentRunStatus.CANCELLED.name());
        payload.put("finishedAt", now.format(TIME_FORMAT));
        eventService.append(runId, "run.cancelled", payload);
        return true;
    }

    private ObjectNode usageNode(AgentRun run) {
        ObjectNode usage = objectMapper.createObjectNode();
        usage.put("promptTokens", run == null || run.getPromptTokens() == null ? 0 : run.getPromptTokens());
        usage.put("completionTokens", run == null || run.getCompletionTokens() == null ? 0 : run.getCompletionTokens());
        usage.put("totalTokens", run == null || run.getTotalTokens() == null ? 0 : run.getTotalTokens());
        usage.put("modelCalls", run == null || run.getModelCalls() == null ? 0 : run.getModelCalls());
        return usage;
    }

    private JsonNode parseMeta(String metaJson) {
        if (metaJson == null || metaJson.isBlank()) {
            return objectMapper.nullNode();
        }
        try {
            return objectMapper.readTree(metaJson);
        } catch (Exception e) {
            return objectMapper.nullNode();
        }
    }
}
