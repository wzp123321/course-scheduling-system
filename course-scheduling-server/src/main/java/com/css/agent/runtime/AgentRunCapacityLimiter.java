package com.css.agent.runtime;

import com.css.agent.config.AgentProperties;
import org.springframework.stereotype.Component;

import java.util.concurrent.Semaphore;

/**
 * 单实例容量许可：maxConcurrentRuns + runQueueCapacity。
 * 创建 run 事务内先 tryReserve，提交后交给线程池；提交失败/事务回滚释放。
 */
@Component
public class AgentRunCapacityLimiter {

    private final Semaphore permits;

    public AgentRunCapacityLimiter(AgentProperties properties) {
        int total = Math.max(1, properties.getMaxConcurrentRuns())
                + Math.max(0, properties.getRunQueueCapacity());
        this.permits = new Semaphore(total);
    }

    public boolean tryReserve() {
        return permits.tryAcquire();
    }

    public void release() {
        permits.release();
    }

    public int availablePermits() {
        return permits.availablePermits();
    }
}
