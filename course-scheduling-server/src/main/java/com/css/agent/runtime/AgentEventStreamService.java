package com.css.agent.runtime;

import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentRun;
import com.css.agent.entity.AgentRunEvent;
import com.css.agent.mapper.AgentRunEventMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 进程内 SSE 分发：per-run 锁内「读库补发 afterSeq 之后的事件 → 已结束则关闭 → 否则注册 emitter」，
 * 实时 publish 在同一锁内发送，保证不漏不重；终态事件后关闭所有订阅。
 * 仅进程内分发，刷新/断线恢复依赖 agent_run_event 持久化。
 */
@Service
public class AgentEventStreamService {

    public static final Set<String> TERMINAL_EVENTS = Set.of(
            "run.completed", "run.failed", "run.cancelled", "run.waiting_confirmation");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AgentProperties properties;
    private final AgentRunEventMapper eventMapper;
    private final AgentRunMapper runMapper;
    private final ObjectMapper objectMapper;
    private final AgentRunRegistry registry;
    private final ConcurrentHashMap<Long, RunStream> streams = new ConcurrentHashMap<>();

    public AgentEventStreamService(AgentProperties properties, AgentRunEventMapper eventMapper,
                                   AgentRunMapper runMapper, ObjectMapper objectMapper,
                                   AgentRunRegistry registry) {
        this.properties = properties;
        this.eventMapper = eventMapper;
        this.runMapper = runMapper;
        this.objectMapper = objectMapper;
        this.registry = registry;
    }

    /** 创建订阅；归属/存在校验失败抛 40401，超出订阅上限抛 AGENT_RUN_BUSY。 */
    public SseEmitter subscribe(Long teacherId, Long runId, int afterSeq) {
        if (runId == null || teacherId == null) {
            throw BizException.notFound();
        }
        int after = Math.max(0, afterSeq);
        while (true) {
            RunStream stream = streams.computeIfAbsent(runId, id -> new RunStream(registry.runLock(id)));
            stream.lock.lock();
            try {
                if (stream.finished) {
                    continue;
                }
                AgentRun run = runMapper.selectById(runId);
                if (run == null || !teacherId.equals(run.getTeacherId())) {
                    throw BizException.notFound();
                }
                List<AgentRunEvent> backlog = eventMapper.selectAfter(runId, after);
                boolean runFinished = AgentRunStatus.parse(run.getStatus()) != null
                        && AgentRunStatus.parse(run.getStatus()).isFinished();
                if (runFinished) {
                    SseEmitter emitter = new SseEmitter((long) properties.getSseTimeoutMs());
                    Subscriber subscriber = new Subscriber(emitter, after);
                    try {
                        for (AgentRunEvent event : backlog) {
                            sendEvent(subscriber, event);
                        }
                        emitter.complete();
                    } catch (Exception e) {
                        safeCompleteWithError(emitter, e);
                    }
                    // 已终态订阅不会注册为活跃订阅；清掉本次只为补发而创建的占位 RunStream，避免映射泄漏
                    streams.remove(runId, stream);
                    return emitter;
                }
                if (stream.subscribers.size() >= properties.getMaxSseSubscribersPerRun()) {
                    throw BizException.of(ErrorCode.AGENT_RUN_BUSY, "事件流订阅数已达上限，请使用状态查询或稍后重试");
                }
                SseEmitter emitter = new SseEmitter((long) properties.getSseTimeoutMs());
                Subscriber subscriber = new Subscriber(emitter, after);
                emitter.onCompletion(() -> removeSubscriber(runId, stream, subscriber));
                emitter.onTimeout(() -> removeSubscriber(runId, stream, subscriber));
                emitter.onError(error -> removeSubscriber(runId, stream, subscriber));
                stream.subscribers.add(subscriber);
                try {
                    for (AgentRunEvent event : backlog) {
                        sendEvent(subscriber, event);
                    }
                } catch (Exception e) {
                    removeSubscriber(runId, stream, subscriber);
                    safeCompleteWithError(emitter, e);
                }
                return emitter;
            } finally {
                stream.lock.unlock();
            }
        }
    }

    /** 实时发布：只向已注册且尚未发送该 seq 的订阅者发送；终态事件发送后关闭全部订阅。 */
    public void publish(AgentRunEvent event) {
        if (event == null || event.getRunId() == null) {
            return;
        }
        RunStream stream = streams.get(event.getRunId());
        if (stream == null) {
            return;
        }
        boolean terminal = TERMINAL_EVENTS.contains(event.getEventType());
        stream.lock.lock();
        try {
            if (stream.finished) {
                return;
            }
            List<Subscriber> snapshot = new ArrayList<>(stream.subscribers);
            for (Subscriber subscriber : snapshot) {
                if (event.getSeq() == null || event.getSeq() <= subscriber.lastSeq) {
                    continue;
                }
                try {
                    sendEvent(subscriber, event);
                } catch (Exception e) {
                    stream.subscribers.remove(subscriber);
                    subscriber.emitter.complete();
                }
            }
            if (terminal) {
                stream.finished = true;
                for (Subscriber subscriber : stream.subscribers) {
                    try {
                        subscriber.emitter.complete();
                    } catch (Exception ignored) {
                        // 连接已断：只移除订阅
                    }
                }
                stream.subscribers.clear();
                streams.remove(event.getRunId(), stream);
            }
        } finally {
            stream.lock.unlock();
        }
    }

    /** 运行线程结束时兜底关闭该 run 的剩余订阅（正常终态事件已先关闭）。 */
    public void closeRun(Long runId) {
        RunStream stream = streams.remove(runId);
        if (stream == null) {
            return;
        }
        stream.lock.lock();
        try {
            stream.finished = true;
            for (Subscriber subscriber : stream.subscribers) {
                try {
                    subscriber.emitter.complete();
                } catch (Exception ignored) {
                    // ignore
                }
            }
            stream.subscribers.clear();
        } finally {
            stream.lock.unlock();
        }
    }

    /** 心跳：发送注释行，不分配 seq、不写库。 */
    public void heartbeat() {
        for (RunStream stream : streams.values()) {
            stream.lock.lock();
            try {
                if (stream.finished) {
                    continue;
                }
                List<Subscriber> snapshot = new ArrayList<>(stream.subscribers);
                for (Subscriber subscriber : snapshot) {
                    try {
                        subscriber.emitter.send(SseEmitter.event().comment(" heartbeat"));
                    } catch (Exception e) {
                        stream.subscribers.remove(subscriber);
                        try {
                            subscriber.emitter.complete();
                        } catch (Exception ignored) {
                            // ignore
                        }
                    }
                }
            } finally {
                stream.lock.unlock();
            }
        }
    }

    public int activeSubscriberCount(Long runId) {
        RunStream stream = streams.get(runId);
        if (stream == null) {
            return 0;
        }
        stream.lock.lock();
        try {
            return stream.subscribers.size();
        } finally {
            stream.lock.unlock();
        }
    }

    private void sendEvent(Subscriber subscriber, AgentRunEvent event) throws Exception {
        if (event.getSeq() <= subscriber.lastSeq) {
            return;
        }
        String envelope = envelope(event);
        subscriber.emitter.send(SseEmitter.event()
                .id(String.valueOf(event.getSeq()))
                .name(event.getEventType())
                .data(envelope, MediaType.APPLICATION_JSON));
        subscriber.lastSeq = event.getSeq();
    }

    private String envelope(AgentRunEvent event) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("runId", event.getRunId());
        node.put("seq", event.getSeq());
        node.put("type", event.getEventType());
        node.put("createdAt", event.getCreatedAt() == null ? null
                : event.getCreatedAt().format(TIME_FORMAT));
        try {
            JsonNode payload = event.getPayloadJson() == null
                    ? objectMapper.createObjectNode() : objectMapper.readTree(event.getPayloadJson());
            node.set("payload", payload);
        } catch (Exception e) {
            node.set("payload", objectMapper.createObjectNode());
        }
        return node.toString();
    }

    private void removeSubscriber(Long runId, RunStream stream, Subscriber subscriber) {
        stream.lock.lock();
        try {
            stream.subscribers.remove(subscriber);
        } finally {
            stream.lock.unlock();
        }
    }

    private static void safeCompleteWithError(SseEmitter emitter, Exception error) {
        try {
            emitter.completeWithError(error);
        } catch (Exception ignored) {
            // ignore
        }
    }

    private static final class RunStream {
        private final ReentrantLock lock;
        private final List<Subscriber> subscribers = new ArrayList<>();
        private boolean finished;

        private RunStream(ReentrantLock lock) {
            this.lock = lock;
        }
    }

    private static final class Subscriber {
        private final SseEmitter emitter;
        private int lastSeq;

        private Subscriber(SseEmitter emitter, int lastSeq) {
            this.emitter = emitter;
            this.lastSeq = lastSeq;
        }
    }
}
