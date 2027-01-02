package com.css.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 敏感公开端点限流单元测试（不依赖 Spring 上下文，避免影响其他集成测试窗口）。 */
class SecurityRateLimitFilterTest {

    private final SecurityRateLimitFilter filter = new SecurityRateLimitFilter(new ObjectMapper());

    @Test
    void sensitivePostEndpointReturns42901AfterLimitAndIsolatesIp() throws Exception {
        for (int i = 0; i < 60; i++) {
            assertEquals("", execute("POST", "/api/auth/login", "127.0.0.1").getContentAsString());
        }
        MockHttpServletResponse blocked = execute("POST", "/api/auth/login", "127.0.0.1");
        assertEquals(200, blocked.getStatus());
        assertTrue(blocked.getContentAsString().contains("\"code\":42901"));

        // 其他来源地址不受单个 IP 窗口影响
        assertEquals("", execute("POST", "/api/auth/login", "127.0.0.2").getContentAsString());
    }

    @Test
    void feedbackAssistIsLimitedToTenPerMinutePerIp() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertEquals("", execute("POST", "/api/feedback/assist", "127.0.0.3").getContentAsString());
        }
        MockHttpServletResponse blocked = execute("POST", "/api/feedback/assist", "127.0.0.3");
        assertEquals(200, blocked.getStatus());
        assertTrue(blocked.getContentAsString().contains("\"code\":42901"));
    }

    @Test
    void normalBusinessAndGetRequestsAreNotLimited() throws Exception {
        for (int i = 0; i < 70; i++) {
            assertEquals("", execute("POST", "/api/students/query", "127.0.0.1").getContentAsString());
            assertEquals("", execute("GET", "/api/auth/login", "127.0.0.1").getContentAsString());
        }
    }

    private MockHttpServletResponse execute(String method, String uri, String remoteAddr) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRemoteAddr(remoteAddr);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
