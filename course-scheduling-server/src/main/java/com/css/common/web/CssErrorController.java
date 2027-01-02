package com.css.common.web;

import com.css.common.security.SecurityAuditLogger;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 统一 /error 出口：兜底过滤器链中抛出的异常（不经过 DispatcherServlet 的 @RestControllerAdvice），
 * 避免 Spring Boot 默认错误页泄漏 path / timestamp / exception 等内部信息。
 */
@RestController
public class CssErrorController implements ErrorController {

    @RequestMapping("/error")
    public ResponseEntity<ApiResponse<Object>> error(HttpServletRequest request) {
        Object statusAttr = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int status = statusAttr instanceof Integer code ? code : 500;
        Object uriAttr = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
        String uri = uriAttr instanceof String value ? value : request.getRequestURI();
        String context = "traceId=" + com.css.common.trace.TraceContext.get()
                + " method=" + request.getMethod() + " uri=" + sanitize(uri);

        if (status >= 500) {
            SecurityAuditLogger.audit("INTERNAL_ERROR", request, context);
            return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                    .body(ApiResponse.fail(ErrorCode.INTERNAL_ERROR, ErrorCode.INTERNAL_ERROR.getDefaultMessage(), null));
        }
        if (status == 401) {
            return ResponseEntity.status(401).contentType(MediaType.APPLICATION_JSON)
                    .body(ApiResponse.fail(ErrorCode.UNAUTHENTICATED, ErrorCode.UNAUTHENTICATED.getDefaultMessage(), null));
        }
        if (status == 404) {
            return ResponseEntity.status(404).contentType(MediaType.APPLICATION_JSON)
                    .body(ApiResponse.fail(ErrorCode.NOT_FOUND, ErrorCode.NOT_FOUND.getDefaultMessage(), null));
        }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .body(ApiResponse.fail(ErrorCode.PARAM_INVALID, "请求无法处理", null));
    }

    private static String sanitize(String value) {
        if (value == null) {
            return "-";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                sb.append(' ');
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }
}
