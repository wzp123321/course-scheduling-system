package com.css.agent.runtime;

import com.css.agent.model.AgentModelClient;
import com.css.agent.support.AgentTestDataCleaner;
import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 6.1 缺失模型降级（任务 2.8/5.1 的真实契约）：
 * enabled=true 但 base-url/api-key/model 均未配置时，状态查询报告 modelConfigured=false、
 * disabledReason=MODEL_CONFIG_INCOMPLETE；创建运行在进入事务/入队/调用模型前返回 42404，
 * 不产生会话、run、用户消息，也不占用容量。测试数据库独立，不使用外网。
 */
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/course_scheduling_test_w2_degrade?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true",
        "app.agent.enabled=true",
        "app.agent.base-url=",
        "app.agent.api-key=",
        "app.agent.model=",
        "app.agent.allowed-base-urls="
})
class AgentModelMissingDegradationTest extends AbstractApiTest {

    private static final long TEACHER_ID = 971001L;

    @MockBean
    private AgentModelClient modelClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private AgentTestDataCleaner cleaner;

    @BeforeEach
    void setUp() {
        reset(modelClient);
        jdbcTemplate.update("INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city) "
                + "VALUES (?, ?, 'x', 'W2缺失模型测试教师', '')", TEACHER_ID, "13710010000");
        cleaner.cleanByTeacher(TEACHER_ID);
    }

    @AfterEach
    void tearDown() {
        cleaner.cleanByTeacher(TEACHER_ID);
    }

    @Test
    void statusReportsModelNotConfiguredWithSafeReason() throws Exception {
        String body = mockMvc.perform(post("/api/agent/status").header("X-Source-Client", "web-admin").param("area", "admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.modelConfigured").value(false))
                .andExpect(jsonPath("$.data.disabledReason").value("MODEL_CONFIG_INCOMPLETE"))
                .andExpect(jsonPath("$.data.area").value("admin"))
                .andExpect(jsonPath("$.data.tools").isArray())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse(body.contains("api.example.com"));
        assertFalse(body.toLowerCase().contains("api-key"));
        verify(modelClient, never()).complete(any());
    }

    @Test
    void createRunIsRejectedBeforeTransactionEnqueueOrModelCall() throws Exception {
        String body = mockMvc.perform(post("/api/agent/runs")
                        .header(HttpHeaders.AUTHORIZATION, bearer())
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"area\":\"admin\",\"message\":\"模型未配置时发送\","
                                + "\"clientRequestId\":\"w2-degrade-model-missing\",\"context\":{}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(42404))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("未配置")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(body.contains("AGENT_MODEL_UNAVAILABLE") || body.contains("未配置"));
        verify(modelClient, never()).complete(any());
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_agent_run WHERE teacher_id = ?", Integer.class, TEACHER_ID));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_agent_conversation WHERE teacher_id = ?", Integer.class, TEACHER_ID));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_agent_message WHERE teacher_id = ?", Integer.class, TEACHER_ID));
    }

    private String bearer() {
        return "Bearer " + jwtTokenProvider.generate(TEACHER_ID, "13710010000");
    }
}
