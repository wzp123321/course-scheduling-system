package com.css.common.security;

import com.css.common.enums.SourceClient;

/**
 * 请求线程内的来源端上下文（ThreadLocal）。
 * 无请求线程（定时任务、内部调用）时 {@link #current()} 返回 SYSTEM。
 */
public final class SourceClientContext {

    /** 请求 attribute 键：SourceClientFilter 写入、SourceClientArgumentResolver 读取。 */
    public static final String REQUEST_ATTRIBUTE = SourceClientContext.class.getName() + ".SOURCE_CLIENT";

    private static final ThreadLocal<SourceClient> HOLDER = new ThreadLocal<>();

    private SourceClientContext() {
    }

    public static void set(SourceClient sourceClient) {
        if (sourceClient == null) {
            HOLDER.remove();
        } else {
            HOLDER.set(sourceClient);
        }
    }

    public static SourceClient get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }

    /** 当前线程来源端；无请求线程时返回 SYSTEM。 */
    public static SourceClient current() {
        SourceClient sourceClient = HOLDER.get();
        return sourceClient == null ? SourceClient.SYSTEM : sourceClient;
    }
}
