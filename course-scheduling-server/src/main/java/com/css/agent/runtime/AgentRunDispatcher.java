package com.css.agent.runtime;

import com.css.agent.config.AgentExecutorConfig;
import com.css.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.util.concurrent.RejectedExecutionException;

/**
 * 将 run 投递到有界线程池（容量许可已在创建事务内取得）。
 * 线程池拒绝时释放许可并把 run 标为 FAILED（不重试、不调用模型）。
 */
@Component
public class AgentRunDispatcher {

    private static final Logger log = LoggerFactory.getLogger(AgentRunDispatcher.class);

    private final ThreadPoolTaskExecutor executor;
    private final AgentRunWorker worker;
    private final AgentRunCapacityLimiter capacityLimiter;
    private final AgentRunTerminalizer terminalizer;

    public AgentRunDispatcher(@Qualifier(AgentExecutorConfig.RUN_EXECUTOR) ThreadPoolTaskExecutor executor,
                              AgentRunWorker worker, AgentRunCapacityLimiter capacityLimiter,
                              AgentRunTerminalizer terminalizer) {
        this.executor = executor;
        this.worker = worker;
        this.capacityLimiter = capacityLimiter;
        this.terminalizer = terminalizer;
    }

    /** 提交成功由 worker 在 finally 释放许可；拒绝/失败在此释放并收尾。 */
    public void dispatch(Long runId) {
        try {
            executor.execute(() -> worker.run(runId));
        } catch (RejectedExecutionException e) {
            capacityLimiter.release();
            log.warn("助手运行线程池拒绝 runId={}", runId);
            try {
                terminalizer.fail(runId, ErrorCode.AGENT_RUN_BUSY, "助手运行队列已满，请稍后重新发送");
            } catch (RuntimeException ex) {
                log.error("线程池拒绝后标记运行失败失败 runId={}", runId);
            }
        }
    }
}
