package com.css.common.trace;

import java.util.function.Supplier;

/**
 * 与具体业务（包括智能体）解耦的执行链路上下文（ThreadLocal）。
 * <p>HTTP 请求由 {@link TraceFilter} 在入口统一设置并写入 MDC；非 HTTP 上下文未设置时
 * {@link #get()} 返回 null（operation_log.trace_id 落库为 NULL）。
 * 需要固定链路的执行器应使用 {@link #with(String, java.util.function.Supplier)} 恢复旧值，避免线程复用泄漏。</p>
 */
public final class TraceContext {

    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private TraceContext() {
    }

    /** 设置当前线程链路 ID；null 等价于清理。 */
    public static void set(String traceId) {
        if (traceId == null) {
            HOLDER.remove();
        } else {
            HOLDER.set(traceId);
        }
    }

    /** 当前线程链路 ID；未设置时为 null。 */
    public static String get() {
        return HOLDER.get();
    }

    /** 清理当前线程链路 ID。 */
    public static void clear() {
        HOLDER.remove();
    }

    /**
     * 在指定链路下执行 action，并保证 finally 恢复执行前的旧值（异常路径同样恢复）。
     * <p>若 action 抛异常，异常原样向上抛出；traceId 为 null 表示本次执行不设置链路。</p>
     */
    public static <T> T with(String traceId, Supplier<T> action) {
        if (action == null) {
            throw new IllegalArgumentException("action 不能为空");
        }
        String previous = HOLDER.get();
        set(traceId);
        try {
            return action.get();
        } finally {
            set(previous);
        }
    }
}
