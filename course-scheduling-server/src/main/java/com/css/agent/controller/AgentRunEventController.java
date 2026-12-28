package com.css.agent.controller;

import com.css.agent.runtime.AgentEventStreamService;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.BizException;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 带引用的 SSE：Bearer JWT（由安全过滤链校验），Last-Event-ID 补发，心跳/终态关闭由 AgentEventStreamService 负责。
 * 令牌绝不进入 URL/query。归属/不存在在建立事件流前抛 40401（返回普通 JSON）。
 */
@RestController
@RequestMapping("/api/agent")
public class AgentRunEventController {

    private final AgentEventStreamService eventStreamService;

    public AgentRunEventController(AgentEventStreamService eventStreamService) {
        this.eventStreamService = eventStreamService;
    }

    @PostMapping(value = "/runs/{runId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@CurrentTeacher LoginTeacher teacher, @PathVariable Long runId,
                             @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId,
                             HttpServletResponse response) {
        if (runId == null || runId <= 0) {
            throw BizException.param("runId", "必须为正整数 ID");
        }
        int after = parseLastEventId(lastEventId);
        SseEmitter emitter = eventStreamService.subscribe(teacher.id(), runId, after);
        response.setContentType("text/event-stream;charset=UTF-8");
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setHeader("Connection", "keep-alive");
        response.setHeader("X-Accel-Buffering", "no");
        return emitter;
    }

    /** 缺省 0；必须是 >=0 的整数字符串，否则 40001。 */
    static int parseLastEventId(String lastEventId) {
        if (lastEventId == null || lastEventId.isBlank()) {
            return 0;
        }
        try {
            long value = Long.parseLong(lastEventId.trim());
            if (value < 0 || value > Integer.MAX_VALUE) {
                throw BizException.param("Last-Event-ID", "必须为非负整数序号");
            }
            return (int) value;
        } catch (NumberFormatException e) {
            throw BizException.param("Last-Event-ID", "必须为非负整数序号");
        }
    }
}
