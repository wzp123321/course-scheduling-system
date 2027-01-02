package com.css.auth.service;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录失败退避（进程内，无定时线程）：按「来源地址」与「来源地址 + 手机号」两个维度统计失败次数，
 * 60 秒窗口内失败达到 5 次后进入 60 秒退避期；退避期内一律按登录失败返回（40102，同码同文案）。
 * 手机号维度绑定来源地址，避免攻击者故意输错密码定向锁定他人账号；
 * 状态仅在单实例内存中，重启清零；惰性清理过期条目，避免无限增长。
 */
@Component
public class LoginAttemptGuard {

    private static final long DEFAULT_WINDOW_MILLIS = 60_000L;
    private static final int DEFAULT_MAX_FAILURES = 5;
    private static final long DEFAULT_BACKOFF_MILLIS = 60_000L;
    private static final int CLEANUP_THRESHOLD = 1024;

    private final long windowMillis;
    private final int maxFailures;
    private final long backoffMillis;
    private final Map<String, AttemptState> attempts = new ConcurrentHashMap<>();

    public LoginAttemptGuard() {
        this(DEFAULT_WINDOW_MILLIS, DEFAULT_MAX_FAILURES, DEFAULT_BACKOFF_MILLIS);
    }

    public LoginAttemptGuard(long windowMillis, int maxFailures, long backoffMillis) {
        this.windowMillis = windowMillis;
        this.maxFailures = maxFailures;
        this.backoffMillis = backoffMillis;
    }

    /** 登录入口校验：任一维度处于退避期即抛出 40102（与密码错误同码同文案）。 */
    public void assertNotBlocked(String phone, String remoteAddr) {
        long now = System.currentTimeMillis();
        checkBlocked(phoneKey(phone, remoteAddr), now);
        checkBlocked(ipKey(remoteAddr), now);
        cleanupIfNeeded(now);
    }

    /** 记录一次登录失败：窗口内失败达到阈值后进入退避期。 */
    public void recordFailure(String phone, String remoteAddr) {
        long now = System.currentTimeMillis();
        recordFor(phoneKey(phone, remoteAddr), now);
        recordFor(ipKey(remoteAddr), now);
        cleanupIfNeeded(now);
    }

    /** 登录成功后清除该来源地址的失败记录（含其手机号维度）。 */
    public void clear(String phone, String remoteAddr) {
        removeKey(phoneKey(phone, remoteAddr));
        removeKey(ipKey(remoteAddr));
    }

    /** 清空全部退避状态（测试隔离用）。 */
    public void reset() {
        attempts.clear();
    }

    private void checkBlocked(String key, long now) {
        if (key == null) {
            return;
        }
        AttemptState state = attempts.get(key);
        if (state == null) {
            return;
        }
        synchronized (state) {
            if (now < state.blockedUntil) {
                throw BizException.of(ErrorCode.LOGIN_FAILED);
            }
            // 退避已结束且当前窗口已过期 → 惰性移除
            if (now - state.windowStart >= windowMillis) {
                attempts.remove(key, state);
            }
        }
    }

    private void recordFor(String key, long now) {
        if (key == null) {
            return;
        }
        AttemptState state = attempts.computeIfAbsent(key, k -> new AttemptState(now));
        synchronized (state) {
            if (now < state.blockedUntil) {
                return;
            }
            // 窗口过期或上次退避已结束 → 重新计数
            if (state.blockedUntil > 0L || now - state.windowStart >= windowMillis) {
                state.windowStart = now;
                state.failures = 0;
                state.blockedUntil = 0L;
            }
            state.failures++;
            if (state.failures >= maxFailures) {
                state.blockedUntil = now + backoffMillis;
                state.windowStart = now;
                state.failures = 0;
            }
        }
    }

    private void removeKey(String key) {
        if (key != null) {
            attempts.remove(key);
        }
    }

    /** 达到一定规模时清理已过期且不在退避期的条目（惰性清理，不启定时线程）。 */
    private void cleanupIfNeeded(long now) {
        if (attempts.size() <= CLEANUP_THRESHOLD) {
            return;
        }
        attempts.entrySet().removeIf(entry -> {
            AttemptState state = entry.getValue();
            synchronized (state) {
                return now >= state.blockedUntil && now - state.windowStart >= windowMillis;
            }
        });
    }

    private static String phoneKey(String phone, String remoteAddr) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String ip = remoteAddr == null || remoteAddr.isBlank() ? "-" : remoteAddr.trim();
        return "p:" + phone.trim() + "|" + ip;
    }

    private static String ipKey(String remoteAddr) {
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return null;
        }
        return "ip:" + remoteAddr.trim();
    }

    /** 单维度退避状态：窗口起点、窗口内失败次数、退避截止时间。 */
    private static final class AttemptState {
        private long windowStart;
        private int failures;
        private long blockedUntil;

        private AttemptState(long windowStart) {
            this.windowStart = windowStart;
        }
    }
}
