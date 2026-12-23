package com.css.agent.model;

import java.time.Clock;
import java.time.Instant;

/**
 * 进程内短期熔断器：连续失败达到阈值打开，打开期间直接拒绝；
 * 到期后半开，只放行一个试探请求，成功关闭、失败立即重新打开。
 */
public class AgentModelCircuitBreaker {

    private final int failureThreshold;
    private final long openMillis;
    private final Clock clock;

    private int consecutiveFailures;
    private boolean open;
    private Instant openedAt;
    private boolean probeInFlight;

    public AgentModelCircuitBreaker(int failureThreshold, int openSeconds, Clock clock) {
        this.failureThreshold = Math.max(1, failureThreshold);
        this.openMillis = Math.max(1, openSeconds) * 1000L;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    /** 当前请求是否允许发往模型。半开状态只允许一个试探请求。 */
    public synchronized boolean allowRequest() {
        if (!open) {
            return true;
        }
        Instant now = clock.instant();
        if (openedAt != null && !now.isBefore(openedAt.plusMillis(openMillis))) {
            if (!probeInFlight) {
                probeInFlight = true;
                return true;
            }
            return false;
        }
        return false;
    }

    public synchronized void onSuccess() {
        consecutiveFailures = 0;
        open = false;
        openedAt = null;
        probeInFlight = false;
    }

    public synchronized void onFailure() {
        Instant now = clock.instant();
        if (open && probeInFlight) {
            // 半开试探失败：立即重新计时打开
            openedAt = now;
            probeInFlight = false;
            return;
        }
        consecutiveFailures++;
        if (!open && consecutiveFailures >= failureThreshold) {
            open = true;
            openedAt = now;
            probeInFlight = false;
        }
    }

    public synchronized boolean isOpen() {
        return open;
    }

    public synchronized int consecutiveFailures() {
        return consecutiveFailures;
    }

    public synchronized void reset() {
        consecutiveFailures = 0;
        open = false;
        openedAt = null;
        probeInFlight = false;
    }
}
