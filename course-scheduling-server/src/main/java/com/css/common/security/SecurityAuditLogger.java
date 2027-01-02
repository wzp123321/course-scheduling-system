package com.css.common.security;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 安全审计日志：独立 logger（com.css.security.audit），便于单独采集/告警。
 * 只记录事件类型、方法、路径、教师 ID、来源地址与脱敏摘要，不记录令牌、密码或请求体。
 */
public final class SecurityAuditLogger {

    private static final Logger AUDIT = LoggerFactory.getLogger("com.css.security.audit");

    private SecurityAuditLogger() {
    }

    /** 从当前请求上下文记录安全事件（服务层调用，无请求上下文时仍记录）。 */
    public static void audit(String event, String detail) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        HttpServletRequest request = attributes instanceof ServletRequestAttributes servletAttributes
                ? servletAttributes.getRequest() : null;
        audit(event, request, detail);
    }

    /** 记录一条安全事件；request 为 null 时也允许记录（如异步任务）。 */
    public static void audit(String event, HttpServletRequest request, String detail) {
        String method = request == null ? "-" : request.getMethod();
        String uri = request == null ? "-" : request.getRequestURI();
        String remoteAddr = request == null ? "-" : remoteAddr(request);
        Long teacherId = currentTeacherId();
        String traceId = com.css.common.trace.TraceContext.get();
        AUDIT.info("[SECURITY_AUDIT] traceId={} event={} method={} uri={} teacherId={} remoteAddr={} detail={}",
                traceId == null ? "-" : safeDetail(traceId), event, method, uri,
                teacherId == null ? "-" : teacherId, remoteAddr, safeDetail(detail));
    }

    /** 手机号脱敏：138****8000；非法输入统一返回 "-"。 */
    public static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "-";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    private static Long currentTeacherId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof LoginTeacher teacher)) {
            return null;
        }
        return teacher.id();
    }

    private static String remoteAddr(HttpServletRequest request) {
        String addr = request.getRemoteAddr();
        return addr == null || addr.isBlank() ? "-" : addr;
    }

    /** 清理控制字符，防止日志注入（CRLF / 控制符）。 */
    public static String safeDetail(String detail) {
        if (detail == null || detail.isBlank()) {
            return "-";
        }
        StringBuilder sb = new StringBuilder(detail.length());
        for (int i = 0; i < detail.length(); i++) {
            char ch = detail.charAt(i);
            sb.append(ch < 0x20 || ch == 0x7F ? ' ' : ch);
        }
        return sb.toString();
    }
}
