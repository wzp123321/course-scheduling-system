package com.css.agent.model;

import com.css.agent.config.AgentProperties;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * 模型调用容错包装：仅对 TIMEOUT/RATE_LIMITED/SERVER_ERROR 在 maxRetries 内重试，
 * 指数退避并在每次尝试前检查 run deadline；连续失败由 {@link AgentModelCircuitBreaker} 熔断。
 */
public class AgentResilientModelClient implements AgentModelClient {

    private final AgentModelClient delegate;
    private final int maxRetries;
    private final long retryBackoffMs;
    private final Clock clock;
    private final AgentModelCircuitBreaker circuitBreaker;

    public AgentResilientModelClient(AgentModelClient delegate, AgentProperties properties, Clock clock) {
        this(delegate, properties, new AgentModelCircuitBreaker(properties.getCircuitFailureThreshold(),
                properties.getCircuitOpenSeconds(), clock), clock);
    }

    public AgentResilientModelClient(AgentModelClient delegate, AgentProperties properties,
                                     AgentModelCircuitBreaker circuitBreaker, Clock clock) {
        this.delegate = delegate;
        this.maxRetries = Math.max(0, properties.getMaxRetries());
        this.retryBackoffMs = Math.max(0, properties.getRetryBackoffMs());
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.circuitBreaker = circuitBreaker;
    }

    public AgentModelCircuitBreaker getCircuitBreaker() {
        return circuitBreaker;
    }

    @Override
    public AgentModelResponse complete(AgentModelRequest request) {
        AgentModelException last = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            if (attempt > 0) {
                long backoff = backoffMillis(attempt);
                if (!waitBeforeRetry(request, backoff)) {
                    throw new AgentModelException(AgentModelErrorKind.TIMEOUT);
                }
            }
            if (!circuitBreaker.allowRequest()) {
                throw new AgentModelException(AgentModelErrorKind.CIRCUIT_OPEN);
            }
            try {
                AgentModelResponse response = delegate.complete(request);
                circuitBreaker.onSuccess();
                return response;
            } catch (AgentModelException e) {
                last = e;
                if (e.getKind() == AgentModelErrorKind.CIRCUIT_OPEN) {
                    throw e;
                }
                circuitBreaker.onFailure();
                if (!e.isRetryable() || attempt == maxRetries) {
                    throw e;
                }
            }
        }
        throw last != null ? last : new AgentModelException(AgentModelErrorKind.SERVER_ERROR);
    }

    /**
     * 流式容错：尚未推送任何增量前的瞬时错误可按既有规则重试；
     * 一旦已向用户推出文本增量，本次调用不再重试（避免回答重复），熔断与成功计数不变。
     */
    @Override
    public AgentModelResponse complete(AgentModelRequest request, Consumer<String> onDelta) {
        if (onDelta == null) {
            return complete(request);
        }
        AtomicBoolean deltaEmitted = new AtomicBoolean(false);
        Consumer<String> trackedDelta = chunk -> {
            if (chunk != null && !chunk.isEmpty()) {
                deltaEmitted.set(true);
            }
            onDelta.accept(chunk);
        };
        AgentModelException last = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            if (attempt > 0) {
                long backoff = backoffMillis(attempt);
                if (!waitBeforeRetry(request, backoff)) {
                    throw new AgentModelException(AgentModelErrorKind.TIMEOUT);
                }
            }
            if (!circuitBreaker.allowRequest()) {
                throw new AgentModelException(AgentModelErrorKind.CIRCUIT_OPEN);
            }
            try {
                AgentModelResponse response = delegate.complete(request, trackedDelta);
                circuitBreaker.onSuccess();
                return response;
            } catch (AgentModelException e) {
                last = e;
                if (e.getKind() == AgentModelErrorKind.CIRCUIT_OPEN) {
                    throw e;
                }
                circuitBreaker.onFailure();
                if (deltaEmitted.get() || !e.isRetryable() || attempt == maxRetries) {
                    throw e;
                }
            }
        }
        throw last != null ? last : new AgentModelException(AgentModelErrorKind.SERVER_ERROR);
    }

    private long backoffMillis(int attempt) {
        if (retryBackoffMs <= 0) {
            return 0L;
        }
        int shift = Math.min(6, Math.max(0, attempt - 1));
        return Math.min(30_000L, retryBackoffMs * (1L << shift));
    }

    /** 返回 false 表示截止时间已到或等待被中断。 */
    private boolean waitBeforeRetry(AgentModelRequest request, long backoff) {
        Instant now = clock.instant();
        Instant deadline = request == null ? null : request.deadline();
        if (deadline != null && !now.isBefore(deadline)) {
            return false;
        }
        long sleep = backoff;
        if (deadline != null) {
            long remaining = deadline.toEpochMilli() - now.toEpochMilli();
            sleep = Math.min(sleep, Math.max(0L, remaining));
        }
        if (sleep > 0) {
            try {
                Thread.sleep(sleep);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return deadline == null || clock.instant().isBefore(deadline);
    }
}
