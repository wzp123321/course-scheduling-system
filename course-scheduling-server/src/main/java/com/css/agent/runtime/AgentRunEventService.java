package com.css.agent.runtime;

import com.css.agent.entity.AgentRunEvent;
import com.css.agent.mapper.AgentRunEventMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 运行事件持久化：每个 run 串行分配 seq = max(seq)+1，写库成功后（若在事务中则提交后）发布给 SSE 服务。
 * payload 只存事件载荷对象，不存完整模型请求/提示/工具原文。
 */
@Service
public class AgentRunEventService {

    private final AgentRunEventMapper eventMapper;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final AgentRunRegistry registry;
    private final AgentEventStreamService eventStreamService;

    public AgentRunEventService(AgentRunEventMapper eventMapper, ObjectMapper objectMapper, Clock agentClock,
                                AgentRunRegistry registry, AgentEventStreamService eventStreamService) {
        this.eventMapper = eventMapper;
        this.objectMapper = objectMapper;
        this.clock = agentClock;
        this.registry = registry;
        this.eventStreamService = eventStreamService;
    }

    /** 追加事件并发布；同一 run 的事件在进程内串行。 */
    public AgentRunEvent append(Long runId, String type, JsonNode payload) {
        if (runId == null || type == null || type.isBlank()) {
            throw new IllegalArgumentException("runId/type required");
        }
        ReentrantLock lock = registry.runLock(runId);
        lock.lock();
        try {
            int seq = eventMapper.maxSeq(runId) + 1;
            AgentRunEvent event = new AgentRunEvent();
            event.setRunId(runId);
            event.setSeq(seq);
            event.setEventType(type);
            event.setPayloadJson(payload == null ? "{}" : objectMapper.writeValueAsString(payload));
            event.setCreatedAt(LocalDateTime.now(clock));
            eventMapper.insert(event);
            publishAfterCommit(event);
            return event;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("agent run event payload is not serializable", e);
        } finally {
            lock.unlock();
        }
    }

    private void publishAfterCommit(AgentRunEvent event) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    eventStreamService.publish(event);
                }
            });
        } else {
            eventStreamService.publish(event);
        }
    }

    public List<AgentRunEvent> after(Long runId, int afterSeq) {
        return eventMapper.selectAfter(runId, Math.max(0, afterSeq));
    }

    public int lastSeq(Long runId) {
        return eventMapper.maxSeq(runId);
    }
}
