package com.css.common.security;

import com.css.common.web.ApiResponse;
import com.css.common.web.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 敏感端点限流（进程内，无定时线程）：
 * - 约束注册、登录、令牌刷新、微信绑定、反馈收件箱与 AI 辅助追问（/api/feedback/assist，每 IP 10 次/分钟）；
 * - 普通敏感端点每来源地址 60 秒 60 次、全局 60 秒 300 次；超限时返回 HTTP 200 + 42901 并记安全审计；
 * - 来源地址取 Servlet 容器解析的 remoteAddr（Tomcat 仅信任本机 Nginx 的转发头还原真实 IP），
 *   不信任直连客户端伪造的 X-Forwarded-For / X-Real-IP；配合全局阈值，即使经反向代理或伪造头也无法绕过整体限流。
 * 注意：不注册为 @Component，由 SecurityConfig 实例化。
 */
public class SecurityRateLimitFilter extends OncePerRequestFilter {

    private static final Set<String> PROTECTED_POST_PATHS = Set.of(
            "/api/auth/register",
            "/api/auth/login",
            "/api/auth/refresh",
            "/api/auth/wechat/bind",
            "/api/feedback/assist"
    );
    private static final String FEEDBACK_INBOX_PREFIX = "/api/feedback/inbox/";
    private static final String FEEDBACK_ASSIST_PATH = "/api/feedback/assist";

    private static final long WINDOW_MILLIS = 60_000L;
    private static final int PER_IP_LIMIT = 60;
    private static final int ASSIST_PER_IP_LIMIT = 10;
    private static final int GLOBAL_LIMIT = 300;
    private static final String GLOBAL_KEY = "global";
    private static final int CLEANUP_THRESHOLD = 1024;

    private final ObjectMapper objectMapper;
    private final Map<String, WindowState> windows = new ConcurrentHashMap<>();

    public SecurityRateLimitFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!isProtected(request)) {
            filterChain.doFilter(request, response);
            return;
        }
        boolean assist = FEEDBACK_ASSIST_PATH.equals(request.getRequestURI());
        String ipKey = (assist ? "assist:" : "ip:") + remoteAddr(request);
        int ipLimit = assist ? ASSIST_PER_IP_LIMIT : PER_IP_LIMIT;
        long now = System.currentTimeMillis();
        boolean allowed = allow(ipKey, now, ipLimit) && allow(GLOBAL_KEY, now, GLOBAL_LIMIT);
        cleanupIfNeeded(now);
        if (!allowed) {
            SecurityAuditLogger.audit("RATE_LIMITED", request, "limit=" + ipLimit + "/min/ip");
            response.setStatus(HttpServletResponse.SC_OK);
            response.setContentType("application/json;charset=UTF-8");
            response.setCharacterEncoding("UTF-8");
            objectMapper.writeValue(response.getWriter(),
                    ApiResponse.fail(ErrorCode.RATE_LIMITED, ErrorCode.RATE_LIMITED.getDefaultMessage(), null));
            return;
        }
        filterChain.doFilter(request, response);
    }

    private static boolean isProtected(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return false;
        }
        String uri = request.getRequestURI();
        if (PROTECTED_POST_PATHS.contains(uri)) {
            return true;
        }
        return uri.startsWith(FEEDBACK_INBOX_PREFIX) && !uri.endsWith("/");
    }

    private static String remoteAddr(HttpServletRequest request) {
        String addr = request.getRemoteAddr();
        return addr == null || addr.isBlank() ? "unknown" : addr.trim();
    }

    private boolean allow(String key, long now, int limit) {
        WindowState state = windows.computeIfAbsent(key, k -> new WindowState(now));
        synchronized (state) {
            if (now - state.windowStart >= WINDOW_MILLIS) {
                state.windowStart = now;
                state.count = 0;
            }
            if (state.count >= limit) {
                return false;
            }
            state.count++;
            return true;
        }
    }

    private void cleanupIfNeeded(long now) {
        if (windows.size() <= CLEANUP_THRESHOLD) {
            return;
        }
        windows.entrySet().removeIf(entry -> {
            synchronized (entry.getValue()) {
                return now - entry.getValue().windowStart >= WINDOW_MILLIS;
            }
        });
    }

    /** 清空全部限流窗口（测试隔离用）。 */
    public void reset() {
        windows.clear();
    }

    private static final class WindowState {
        private long windowStart;
        private int count;

        private WindowState(long windowStart) {
            this.windowStart = windowStart;
        }
    }
}
