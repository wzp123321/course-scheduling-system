package com.css.agent.runtime;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * SSE 心跳（默认 15 秒，配置 app.agent.heartbeat-ms）。只发注释行，不分配 seq。
 */
@Component
public class AgentSseHeartbeat {

    private final AgentEventStreamService eventStreamService;

    public AgentSseHeartbeat(AgentEventStreamService eventStreamService) {
        this.eventStreamService = eventStreamService;
    }

    @Scheduled(fixedDelayString = "${app.agent.heartbeat-ms:15000}")
    public void ping() {
        eventStreamService.heartbeat();
    }
}
