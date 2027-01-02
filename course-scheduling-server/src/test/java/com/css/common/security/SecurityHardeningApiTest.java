package com.css.common.security;

import ch.qos.logback.classic.Logger;
import jakarta.servlet.http.HttpServletResponse;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.css.common.config.AuthProperties;
import com.css.common.trace.TraceContext;
import com.css.support.AbstractApiTest;
import com.css.support.ProbeConfig;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 安全响应头与安全审计日志集成测试。 */
@Import(ProbeConfig.class)
class SecurityHardeningApiTest extends AbstractApiTest {

    private static final String PHONE = "13800138000";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AuthProperties authProperties;

    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("""
                INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city, profile_completed)
                VALUES (1, ?, '$2a$10$Df5ThKNXLRG.f5kxNWBaOu022zDjWehd.8aT5QHENUjzmtQQC8fWy', '测试老师', '杭州', 1)
                """, PHONE);
        Logger auditLogger = (Logger) LoggerFactory.getLogger("com.css.security.audit");
        appender = new ListAppender<>();
        appender.start();
        auditLogger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        Logger auditLogger = (Logger) LoggerFactory.getLogger("com.css.security.audit");
        auditLogger.detachAppender(appender);
        appender.stop();
    }

    @Test
    void securityHeadersArePresentAndNotDuplicated() throws Exception {
        MvcResult unauthorized = mockMvc.perform(post("/api/meta/enums")
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized())
                .andReturn();
        assertSecurityHeaders(unauthorized);

        String bearer = "Bearer " + jwtTokenProvider.generate(1L, PHONE);
        MvcResult authorized = mockMvc.perform(post("/api/meta/enums")
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        assertSecurityHeaders(authorized);
    }

    @Test
    void securityRejectionsAreAuditedWithoutSensitiveValues() throws Exception {
        String bearer = "Bearer " + jwtTokenProvider.generate(1L, PHONE);
        mockMvc.perform(post("/api/meta/enums")
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/test/probe/echo")
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType("application/json")
                        .content("{\"a\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));

        List<String> messages = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertTrue(messages.stream().anyMatch(m -> m.contains("event=AUTH_REJECTED")), "应记录未认证审计");
        assertTrue(messages.stream().anyMatch(m -> m.contains("event=SOURCE_CLIENT_REJECTED")), "应记录来源端拒绝审计");
        assertFalse(messages.stream().anyMatch(m -> m.contains(bearer)), "审计日志不得包含令牌");
    }

    @Test
    void registrationCanBeDisabled() throws Exception {
        boolean original = authProperties.isRegistrationEnabled();
        authProperties.setRegistrationEnabled(false);
        try {
            mockMvc.perform(post("/api/auth/register")
                            .header("X-Source-Client", "web-admin")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"phone\":\"13900139000\",\"password\":\"password1\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(40301));
        } finally {
            authProperties.setRegistrationEnabled(original);
        }
    }

    @Test
    void logoutRevokesAllIssuedTokens() throws Exception {
        jdbcTemplate.update("""
                INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city, profile_completed)
                VALUES (9001, '13900009001', '$2a$10$Df5ThKNXLRG.f5kxNWBaOu022zDjWehd.8aT5QHENUjzmtQQC8fWy', '登出老师', '杭州', 1)
                """);
        String token = "Bearer " + jwtTokenProvider.generate(9001L, "13900009001");
        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 登出后旧令牌立即失效
        mockMvc.perform(post("/api/meta/enums")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void internalErrorLogsFullExceptionAndReturnsConcreteMessage() throws Exception {
        String bearer = "Bearer " + jwtTokenProvider.generate(1L, PHONE);
        Logger appLogger = (Logger) LoggerFactory.getLogger("com.css.common.web.GlobalExceptionHandler");
        ListAppender<ILoggingEvent> errorAppender = new ListAppender<>();
        errorAppender.start();
        appLogger.addAppender(errorAppender);
        try {
            mockMvc.perform(post("/api/test/probe/internal-error")
                            .header(HttpHeaders.AUTHORIZATION, bearer)
                            .header("X-Source-Client", "web-admin"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(50000))
                    .andExpect(jsonPath("$.message").value("文件保存失败，请重试"));

            assertTrue(errorAppender.list.stream()
                            .anyMatch(e -> e.getLevel() == ch.qos.logback.classic.Level.ERROR
                                    && e.getThrowableProxy() != null
                                    && e.getFormattedMessage().contains("文件保存失败，请重试")),
                    "服务端应完整打印异常详情与堆栈");
            assertTrue(appender.list.stream().anyMatch(m -> m.getFormattedMessage().contains("event=INTERNAL_ERROR")),
                    "内部错误应写安全审计");
        } finally {
            appLogger.detachAppender(errorAppender);
            errorAppender.stop();
        }
    }

    @Test
    void traceIdIsPropagatedToLogsAndCleanedAfterRequest() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/meta/enums")
                        .header("X-Request-Id", "req-abc-123")
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized())
                .andReturn();
        assertEquals("req-abc-123", result.getResponse().getHeader("X-Request-Id"));
        assertTrue(appender.list.stream()
                .anyMatch(m -> m.getFormattedMessage().contains("traceId=req-abc-123")
                        && m.getFormattedMessage().contains("event=AUTH_REJECTED")),
                "审计日志应带请求 traceId");
        assertEquals(null, TraceContext.get(), "请求结束后 ThreadLocal 应清理");
        assertEquals(null, org.slf4j.MDC.get("traceId"), "请求结束后 MDC 应清理");

        // 非法 X-Request-Id（含 CRLF）不得透传，防止日志注入
        MvcResult unsafe = mockMvc.perform(post("/api/meta/enums")
                        .header("X-Request-Id", "bad\r\nSet-Cookie: x=y")
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isUnauthorized())
                .andReturn();
        String regenerated = unsafe.getResponse().getHeader("X-Request-Id");
        assertTrue(regenerated != null && regenerated.matches("[a-f0-9]{32}"),
                "非法请求头应重新生成安全 traceId");
    }

    @Test
    void errorEndpointReturnsUnifiedResponseWithoutInternalDetails() throws Exception {
        MvcResult result = mockMvc.perform(get("/error")
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/api/secret\r\nSet-Cookie: x=y"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(50000))
                .andExpect(jsonPath("$.message").value("系统内部错误"))
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains("secret"), "错误响应不得回显请求路径");
        assertFalse(body.contains("timestamp"), "错误响应不得暴露内部字段");
    }

    private static void assertSecurityHeaders(MvcResult result) {
        HttpServletResponse response = result.getResponse();
        assertEquals("nosniff", singleHeader(response, "X-Content-Type-Options"));
        assertEquals("SAMEORIGIN", singleHeader(response, "X-Frame-Options"));
        assertEquals("same-origin", singleHeader(response, "Referrer-Policy"));
        String csp = singleHeader(response, "Content-Security-Policy");
        assertTrue(csp.contains("script-src 'self'"), "CSP 应限制脚本为同源");
        assertFalse(csp.contains("unsafe-eval"), "CSP 不得放开 unsafe-eval");
        assertTrue(singleHeader(response, "Cache-Control").contains("no-store"), "API 响应不得缓存");
    }

    private static String singleHeader(HttpServletResponse response, String name) {
        var values = response.getHeaders(name);
        assertEquals(1, values.size(), name + " 应只有一个值，避免 Nginx 与后端叠加重复头");
        return values.iterator().next();
    }
}
