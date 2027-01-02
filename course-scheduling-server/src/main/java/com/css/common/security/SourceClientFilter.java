package com.css.common.security;

import com.css.common.enums.SourceClient;
import com.css.common.web.ApiResponse;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * 写请求（POST/PUT/PATCH/DELETE）校验 X-Source-Client：
 * 仅接受 web-admin / web-workbench / miniapp；缺失、非法或 system → HTTP 200 + {"code":40003,...}。
 * 合法则写入 ThreadLocal（SourceClientContext）与 request attribute，请求结束 finally 清理。
 * GET 等读请求不要求、不设置。注意：不注册为 @Component，由 SecurityConfig 实例化。
 */
public class SourceClientFilter extends OncePerRequestFilter {

    public static final String HEADER_SOURCE_CLIENT = "X-Source-Client";

    private static final Set<String> WRITE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final ObjectMapper objectMapper;

    public SourceClientFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!WRITE_METHODS.contains(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }
        SourceClient sourceClient;
        try {
            sourceClient = SourceClient.ofHeader(request.getHeader(HEADER_SOURCE_CLIENT));
        } catch (BizException ex) {
            writeSourceClientError(request, response, ex.getErrorCode());
            return;
        }
        SourceClientContext.set(sourceClient);
        request.setAttribute(SourceClientContext.REQUEST_ATTRIBUTE, sourceClient);
        try {
            filterChain.doFilter(request, response);
        } finally {
            SourceClientContext.clear();
        }
    }

    private void writeSourceClientError(HttpServletRequest request, HttpServletResponse response, ErrorCode errorCode)
            throws IOException {
        SecurityAuditLogger.audit("SOURCE_CLIENT_REJECTED", request, "code=" + errorCode.getCode());
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("application/json;charset=UTF-8");
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(),
                ApiResponse.fail(errorCode, errorCode.getDefaultMessage(), null));
    }
}
