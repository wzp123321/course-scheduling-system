package com.css.agent.runtime;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentRunMapper;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.web.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 运行失败收尾（启动恢复/线程池拒绝/运行循环异常统一入口）：
 * 教师行锁 → run 行锁 → 仅 RUNNING 可迁移 FAILED，清零预留，同事务追加 run.failed 事件（提交后发布）。
 */
@Component
public class AgentRunTerminalizer {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AgentRunMapper runMapper;
    private final TeacherWriteLock teacherWriteLock;
    private final AgentRunEventService eventService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AgentRunTerminalizer(AgentRunMapper runMapper, TeacherWriteLock teacherWriteLock,
                                AgentRunEventService eventService, ObjectMapper objectMapper, Clock agentClock) {
        this.runMapper = runMapper;
        this.teacherWriteLock = teacherWriteLock;
        this.eventService = eventService;
        this.objectMapper = objectMapper;
        this.clock = agentClock;
    }

    /**
     * 将 RUNNING 的 run 置为 FAILED 并追加 run.failed。终态/其他状态不迁移，返回 false。
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean fail(Long runId, ErrorCode errorCode, String message) {
        if (runId == null) {
            return false;
        }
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
        ErrorCode code = errorCode == null ? ErrorCode.INTERNAL_ERROR : errorCode;
        String safeMessage = safeMessage(message, code.getDefaultMessage());
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .eq(AgentRun::getStatus, AgentRunStatus.RUNNING.name())
                .set(AgentRun::getStatus, AgentRunStatus.FAILED.name())
                .set(AgentRun::getErrorCode, code.name())
                .set(AgentRun::getErrorMessage, safeMessage)
                .set(AgentRun::getFinishedAt, now)
                .set(AgentRun::getReservedTokens, 0)
                .set(AgentRun::getUpdatedAt, now));

        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("status", AgentRunStatus.FAILED.name());
        payload.put("finishedAt", now.format(TIME_FORMAT));
        payload.put("errorCode", code.name());
        payload.put("message", safeMessage);
        eventService.append(runId, "run.failed", payload);
        return true;
    }

    public static String safeMessage(String message, String fallback) {
        String text = message == null || message.isBlank() ? fallback : message;
        if (text == null) {
            text = "";
        }
        return text.length() <= 500 ? text : text.substring(0, 500);
    }
}
