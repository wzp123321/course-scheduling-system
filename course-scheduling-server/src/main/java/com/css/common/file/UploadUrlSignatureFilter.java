package com.css.common.file;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * /uploads/** 访问签名校验：仅放行带有效签名且未过期的 GET/HEAD 请求，其余一律 403。
 * 不注册为 @Component，由 SecurityConfig 实例化并挂到安全过滤链。
 */
public class UploadUrlSignatureFilter extends OncePerRequestFilter {

    private final UploadUrlSigner signer;

    public UploadUrlSignatureFilter(UploadUrlSigner signer) {
        this.signer = signer;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null || !uri.startsWith("/uploads/")) {
            return true;
        }
        String method = request.getMethod();
        return !("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!signer.verify(request.getRequestURI(), request.getParameter("exp"), request.getParameter("sig"))) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json;charset=UTF-8");
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write("{\"code\":40101,\"message\":\"图片链接无效或已过期\",\"data\":null}");
            return;
        }
        filterChain.doFilter(request, response);
    }
}
