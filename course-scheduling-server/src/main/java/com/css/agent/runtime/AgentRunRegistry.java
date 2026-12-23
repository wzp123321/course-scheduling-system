package com.css.agent.runtime;

import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 进程内锁登记：per-run（事件序号/SSE 补发注册）与 per-action（失败终态化间隙补充）。
 * 不承担跨实例配额；跨实例串行依赖 teacher 行锁与数据库唯一键。
 */
@Component
public class AgentRunRegistry {

    private final ConcurrentHashMap<Long, ReentrantLock> runLocks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, ReentrantLock> actionLocks = new ConcurrentHashMap<>();

    public ReentrantLock runLock(Long runId) {
        return runLocks.computeIfAbsent(runId, id -> new ReentrantLock());
    }

    public ReentrantLock actionLock(Long actionId) {
        return actionLocks.computeIfAbsent(actionId, id -> new ReentrantLock());
    }
}
