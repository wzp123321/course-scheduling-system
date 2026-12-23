package com.css.agent.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 有界运行线程池：core/max = maxConcurrentRuns，队列 = runQueueCapacity，队列满 AbortPolicy。
 * 容量许可（AgentRunCapacityLimiter）在创建 run 的事务内已先取得，避免大量请求无谓地创建 RUNNING。
 */
@Configuration
public class AgentExecutorConfig {

    public static final String RUN_EXECUTOR = "agentRunExecutor";

    @Bean(name = RUN_EXECUTOR)
    public ThreadPoolTaskExecutor agentRunExecutor(AgentProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.getMaxConcurrentRuns());
        executor.setMaxPoolSize(properties.getMaxConcurrentRuns());
        executor.setQueueCapacity(properties.getRunQueueCapacity());
        executor.setThreadNamePrefix("agent-run-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.setAwaitTerminationSeconds(0);
        executor.initialize();
        return executor;
    }
}
