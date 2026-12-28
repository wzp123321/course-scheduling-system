package com.css.agent.runtime;

import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentAction;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.entity.AgentRun;
import com.css.agent.entity.AgentRunEvent;
import com.css.agent.mapper.AgentActionMapper;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.mapper.AgentRunEventMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.model.AgentModelClient;
import com.css.agent.model.AgentModelToolCall;
import com.css.agent.model.AgentModelResponse;
import com.css.agent.model.AgentModelUsage;
import com.css.agent.policy.AgentArea;
import com.css.agent.service.AgentRetentionJob;
import com.css.agent.support.AgentTestDataCleaner;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolCallExecutor;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.AgentToolRegistry;
import com.css.agent.tool.ToolCall;
import com.css.agent.tool.ToolOutcome;
import com.css.agent.tool.ToolType;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 运行时核心冒烟：状态、会话/运行幂等、区域错配、归属 40401、文本运行落库与事件顺序、SSE 补发/实时/心跳/终态关闭。
 * 使用隔离库 course_scheduling_test_w2；模型客户端由 Mockito 脚本替代，绝不访问外部网络。
 */
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/course_scheduling_test_w2?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true",
        "app.agent.enabled=true",
        "app.agent.base-url=https://api.example.com/v1",
        "app.agent.api-key=sk-w2-integration-test-fake",
        "app.agent.model=fake-model",
        "app.agent.allowed-base-urls=https://api.example.com/v1",
        "app.agent.retry-backoff-ms=0",
        "app.agent.heartbeat-ms=60000"
})
class AgentRuntimeApiTest extends AbstractApiTest {

    private static final long TEACHER_A = 970001L;
    private static final long TEACHER_B = 970002L;
    private static final String PHONE = "13800000000";

    @MockBean
    private AgentModelClient modelClient;
    @MockBean
    private AgentToolCallExecutor toolExecutor;

    @Autowired
    private AgentTestDataCleaner cleaner;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private AgentRunEventService eventService;
    @Autowired
    private AgentEventStreamService eventStreamService;
    @Autowired
    private AgentConversationMapper conversationMapper;
    @Autowired
    private AgentMessageMapper messageMapper;
    @Autowired
    private AgentRunMapper runMapper;
    @Autowired
    private AgentRunEventMapper eventMapper;
    @Autowired
    private AgentActionMapper actionMapper;
    @Autowired
    private AgentToolRegistry toolRegistry;
    @Autowired
    private AgentRetentionJob retentionJob;
    @Autowired
    private AgentRunWorker runWorker;
    @Autowired
    private AgentRunCapacityLimiter capacityLimiter;
    @Autowired
    private AgentRunRecovery runRecovery;
    @Autowired
    private AgentProperties agentProperties;

    @BeforeEach
    void setUp() {
        reset(modelClient);
        // 接口 default 流式重载在 Mockito mock 上不会自动执行，模拟真实实现委托非流式 stub
        doAnswer(inv -> modelClient.complete(inv.getArgument(0)))
                .when(modelClient).complete(any(), any());
        reset(toolExecutor);
        for (long id : new long[]{TEACHER_A, TEACHER_B}) {
            jdbcTemplate.update("INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city) VALUES (?, ?, 'x', 'W2测试教师', '')",
                    id, "138000" + (id % 100000));
        }
        cleaner.cleanByTeacher(TEACHER_A);
        cleaner.cleanByTeacher(TEACHER_B);
    }

    @Test
    void prepareToolCallStopsAtWaitingConfirmationAndEmitsActionProposed() throws Exception {
        long teacherId = TEACHER_A;
        AgentConversation conversation = insertConversation(teacherId, "admin");
        AgentRun run = insertRun(conversation.getId(), teacherId, "RUNNING");
        AgentTool prepare = toolRegistry.byType(AgentArea.ADMIN, ToolType.PREPARE).get(0);
        when(modelClient.complete(any())).thenReturn(new AgentModelResponse(null,
                List.of(new AgentModelToolCall("call_prepare_1", prepare.name(), "{}")), "tool_calls", null));
        when(toolExecutor.execute(any(AgentToolContext.class), any(ToolCall.class))).thenAnswer(invocation -> {
            AgentToolContext toolContext = invocation.getArgument(0);
            AgentAction action = insertAction(toolContext.getRunId(), toolContext.getConversationId(),
                    toolContext.getTeacherId(), "EXECUTABLE", "PROPOSED", "STUDENT_UPDATE");
            ObjectNode data = objectMapper.createObjectNode();
            data.put("id", action.getId());
            data.put("actionId", action.getId());
            return ToolOutcome.success(data);
        });

        assertTrue(capacityLimiter.tryReserve());
        runWorker.run(run.getId());

        AgentRun finished = runMapper.selectById(run.getId());
        assertEquals("WAITING_CONFIRMATION", finished.getStatus());
        assertTrue(finished.getFinalMessageId() == null);
        List<AgentRunEvent> events = eventMapper.selectAfter(run.getId(), 0);
        assertEquals(List.of("run.started", "action.proposed", "run.waiting_confirmation"),
                events.stream().map(AgentRunEvent::getEventType).toList());
        JsonNode proposed = objectMapper.readTree(events.get(1).getPayloadJson());
        assertEquals("EXECUTABLE", proposed.path("mode").asText());
        assertEquals("PROPOSED", proposed.path("status").asText());
        assertEquals("rev-1", proposed.path("revision").asText());
        assertTrue(proposed.path("actionId").asLong() > 0);
        assertTrue(proposed.has("kindLabel") && proposed.has("preview") && proposed.has("expiresAt"));
        JsonNode waiting = objectMapper.readTree(events.get(2).getPayloadJson());
        assertEquals(proposed.path("actionId").asLong(), waiting.path("actionId").asLong());

        mockMvc.perform(post("/api/agent/runs/{id}", run.getId()).header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, bearer(teacherId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.run.status").value("WAITING_CONFIRMATION"))
                .andExpect(jsonPath("$.data.actions.length()").value(1))
                .andExpect(jsonPath("$.data.actions[0].id").value(proposed.path("actionId").asLong()))
                .andExpect(jsonPath("$.data.actions[0].status").value("PROPOSED"));
    }

    @Test
    void guideToolCallCompletesWithGuidedProposedEventAndActionId() throws Exception {
        long teacherId = TEACHER_A;
        AgentConversation conversation = insertConversation(teacherId, "admin");
        AgentRun run = insertRun(conversation.getId(), teacherId, "RUNNING");
        AgentTool guide = toolRegistry.byType(AgentArea.ADMIN, ToolType.GUIDE).get(0);
        when(modelClient.complete(any())).thenReturn(new AgentModelResponse(null,
                List.of(new AgentModelToolCall("call_guide_1", guide.name(), "{}")), "tool_calls", null));
        when(toolExecutor.execute(any(AgentToolContext.class), any(ToolCall.class))).thenAnswer(invocation -> {
            AgentToolContext toolContext = invocation.getArgument(0);
            AgentAction action = insertAction(toolContext.getRunId(), toolContext.getConversationId(),
                    toolContext.getTeacherId(), "GUIDED", "GUIDE_ONLY", "STUDENT_PAUSE");
            ObjectNode data = objectMapper.createObjectNode();
            data.put("id", action.getId());
            data.put("actionId", action.getId());
            return ToolOutcome.success(data);
        });

        assertTrue(capacityLimiter.tryReserve());
        runWorker.run(run.getId());

        AgentRun finished = runMapper.selectById(run.getId());
        assertEquals("COMPLETED", finished.getStatus());
        assertTrue(finished.getFinalMessageId() == null);
        List<AgentRunEvent> events = eventMapper.selectAfter(run.getId(), 0);
        assertEquals(List.of("run.started", "guided.proposed", "run.completed"),
                events.stream().map(AgentRunEvent::getEventType).toList());
        JsonNode guided = objectMapper.readTree(events.get(1).getPayloadJson());
        assertEquals("GUIDED", guided.path("mode").asText());
        assertEquals("GUIDE_ONLY", guided.path("status").asText());
        assertEquals("STUDENT_PAUSE", guided.path("kind").asText());
        JsonNode completed = objectMapper.readTree(events.get(2).getPayloadJson());
        assertEquals(guided.path("actionId").asLong(), completed.path("actionId").asLong());
        assertTrue(completed.path("finalMessageId").isNull());
    }

    @Test
    void streamingDeltasArePersistedWithContinuousSeqAndCompletedFinalizesOnce() throws Exception {
        long teacherId = TEACHER_A;
        AgentConversation conversation = insertConversation(teacherId, "admin");
        AgentRun run = insertRun(conversation.getId(), teacherId, "RUNNING");
        doAnswer(invocation -> {
            Consumer<String> onDelta = invocation.getArgument(1);
            onDelta.accept("本月收入");
            onDelta.accept("为 1200 元");
            return new AgentModelResponse("本月收入为 1200 元", List.of(), "stop", null);
        }).when(modelClient).complete(any(), any());

        assertTrue(capacityLimiter.tryReserve());
        runWorker.run(run.getId());

        List<AgentRunEvent> events = eventMapper.selectAfter(run.getId(), 0);
        assertEquals(List.of("run.started", "message.delta", "message.delta", "message.completed", "run.completed"),
                events.stream().map(AgentRunEvent::getEventType).toList());
        for (int i = 0; i < events.size(); i++) {
            assertEquals(i + 1, events.get(i).getSeq(), "流式增量与既有事件共用连续 seq");
        }
        assertEquals("本月收入", objectMapper.readTree(events.get(1).getPayloadJson()).path("delta").asText());
        assertEquals("为 1200 元", objectMapper.readTree(events.get(2).getPayloadJson()).path("delta").asText());
        assertEquals("本月收入为 1200 元",
                objectMapper.readTree(events.get(3).getPayloadJson()).path("content").asText());
        assertEquals("COMPLETED", runMapper.selectById(run.getId()).getStatus());
    }

    @Test
    void cancelDuringModelCallEndsCancelledAndDoesNotPersistAssistantMessage() throws Exception {
        long teacherId = TEACHER_A;
        CountDownLatch modelStarted = new CountDownLatch(1);
        CountDownLatch releaseModel = new CountDownLatch(1);
        when(modelClient.complete(any())).thenAnswer(invocation -> {
            modelStarted.countDown();
            try {
                releaseModel.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new AgentModelResponse("迟到的回答", List.of(), "stop", AgentModelUsage.of(10, 5, 15));
        });
        String body = "{\"area\":\"admin\",\"message\":\"取消测试\",\"clientRequestId\":\"w2-cancel-" + UUID.randomUUID() + "\",\"context\":{}}";
        MvcResult created = mockMvc.perform(post("/api/agent/runs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        long runId = objectMapper.readTree(created.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("runId").asLong();
        assertTrue(modelStarted.await(5, TimeUnit.SECONDS), "worker 应已进入模型调用");

        mockMvc.perform(post("/api/agent/runs/{id}/cancel", runId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .header("X-Source-Client", "web-admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.cancelRequested").value(true));
        releaseModel.countDown();

        JsonNode detail = awaitFinished(runId, teacherId, 10000);
        assertEquals("CANCELLED", detail.path("data").path("run").path("status").asText());
        assertTrue(detail.path("data").path("assistantMessage").isNull());
        List<AgentRunEvent> events = eventMapper.selectAfter(runId, 0);
        assertEquals(List.of("run.started", "run.cancelled"),
                events.stream().map(AgentRunEvent::getEventType).toList());
        assertEquals("CANCELLED", objectMapper.readTree(events.get(1).getPayloadJson()).path("status").asText());
        assertEquals(15, detail.path("data").path("run").path("usage").path("totalTokens").asInt());
    }

    @Test
    void longHistoryIsSummarizedBeforeAnswerAndKeepsRecentMessagesOutOfSummary() throws Exception {
        long teacherId = TEACHER_A;
        AgentConversation conversation = insertConversation(teacherId, "admin");
        List<AgentMessage> earlier = new ArrayList<>();
        for (int i = 0; i < 32; i++) {
            AgentMessage message = new AgentMessage();
            message.setConversationId(conversation.getId());
            message.setTeacherId(teacherId);
            message.setRole(i % 2 == 0 ? "USER" : "ASSISTANT");
            message.setContent("历史消息 " + i);
            message.setCreatedAt(LocalDateTime.now().minusMinutes(40 - i));
            messageMapper.insert(message);
            earlier.add(message);
        }
        when(modelClient.complete(any())).thenReturn(
                new AgentModelResponse("早前对话摘要：做过若干查询。", List.of(), "stop", AgentModelUsage.of(200, 30, 230)),
                new AgentModelResponse("根据历史上下文给出的最终回答。", List.of(), "stop", AgentModelUsage.of(120, 20, 140)));
        String body = "{\"conversationId\":" + conversation.getId() + ",\"area\":\"admin\",\"message\":\"请接着上次继续\","
                + "\"clientRequestId\":\"w2-summary-" + UUID.randomUUID() + "\",\"context\":{}}";
        MvcResult created = mockMvc.perform(post("/api/agent/runs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        long runId = objectMapper.readTree(created.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("runId").asLong();

        JsonNode detail = awaitFinished(runId, teacherId, 10000);
        assertEquals("COMPLETED", detail.path("data").path("run").path("status").asText());
        assertEquals("根据历史上下文给出的最终回答。",
                detail.path("data").path("assistantMessage").path("content").asText());
        assertEquals(2, detail.path("data").path("run").path("usage").path("modelCalls").asInt());
        assertEquals(370, detail.path("data").path("run").path("usage").path("totalTokens").asInt());
        long expectedUntil = earlier.get(20).getId();
        AgentConversation updated = conversationMapper.selectById(conversation.getId());
        assertEquals("早前对话摘要：做过若干查询。", updated.getSummary());
        assertEquals(expectedUntil, updated.getSummaryUntilMessageId(),
                "32 条历史中应为最早的 21 条生成摘要，保留最近 11 条与当前用户消息");
        assertNotNull(updated.getSummaryUpdatedAt());
        List<AgentRunEvent> events = eventMapper.selectAfter(runId, 0);
        assertEquals(List.of("run.started", "message.completed", "run.completed"),
                events.stream().map(AgentRunEvent::getEventType).toList());
    }

    @Test
    void retentionPurgesExpiredOriginalTextKeepsAuditRowsAndLeavesUnexpiredOrRunningData() {
        long teacherId = TEACHER_A;
        String retainedTrace = "keep-trace-" + UUID.randomUUID();
        LocalDateTime confirmedAt = LocalDateTime.now().minusDays(40).withNano(0).plusMinutes(2);
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime old = now.minusDays(40);
        AgentConversation oldConversation = insertConversation(teacherId, "admin");
        oldConversation.setUpdatedAt(old.minusDays(1));
        oldConversation.setSummary("旧摘要");
        oldConversation.setSummaryUntilMessageId(123L);
        oldConversation.setSummaryUpdatedAt(old);
        conversationMapper.updateById(oldConversation);
        AgentRun oldRun = insertRun(oldConversation.getId(), teacherId, "COMPLETED");
        AgentRun oldRunUpdate = new AgentRun();
        oldRunUpdate.setId(oldRun.getId());
        oldRunUpdate.setCreatedAt(old);
        oldRunUpdate.setFinishedAt(old.plusMinutes(1));
        oldRunUpdate.setErrorCode("AGENT_MODEL_UNAVAILABLE");
        oldRunUpdate.setErrorMessage("旧错误摘要");
        runMapper.updateById(oldRunUpdate);
        AgentMessage oldMessage = new AgentMessage();
        oldMessage.setConversationId(oldConversation.getId());
        oldMessage.setRunId(oldRun.getId());
        oldMessage.setTeacherId(teacherId);
        oldMessage.setRole("USER");
        oldMessage.setContent("到期应清理的旧正文");
        oldMessage.setMetaJson("{\"clarification\":{\"sourceTool\":\"x\"}}");
        oldMessage.setCreatedAt(old);
        messageMapper.insert(oldMessage);
        ObjectNode oldEventPayload = objectMapper.createObjectNode();
        oldEventPayload.put("note", "old");
        eventService.append(oldRun.getId(), "run.started", oldEventPayload);
        jdbcTemplate.update("INSERT INTO css_agent_tool_call (run_id, provider_call_id, tool_name, tool_type, tool_group, status) "
                + "VALUES (?, 'prov-old-1', 'student_search', 'READ_ONLY', 'STUDENT', 'SUCCEEDED')", oldRun.getId());
        AgentAction terminalAction = insertAction(oldRun.getId(), oldConversation.getId(), teacherId,
                "EXECUTABLE", "SUCCEEDED", "STUDENT_UPDATE");
        AgentAction terminalUpdate = new AgentAction();
        terminalUpdate.setId(terminalAction.getId());
        terminalUpdate.setResultJson("{\"ok\":true}");
        terminalUpdate.setErrorMessage("旧动作错误");
        terminalUpdate.setImpactDigest("keep-digest");
        terminalUpdate.setConfirmedAt(confirmedAt);
        terminalUpdate.setExecutedAt(confirmedAt);
        terminalUpdate.setTraceId(retainedTrace);
        actionMapper.updateById(terminalUpdate);
        // 同一 trace 的既有业务日志必须在保留期清理后仍在，并能反查动作审计字段。
        jdbcTemplate.update("INSERT INTO css_operation_log (teacher_id, student_id, object_type, object_id, action, "
                        + "from_status, to_status, remark, actor_id, source_client, trace_id, create_time) "
                        + "VALUES (?, NULL, 'STUDENT', 9001, 'STUDENT_UPDATE', NULL, NULL, ?, ?, 'web-workbench', ?, ?)",
                teacherId, "retention audit", teacherId, retainedTrace, confirmedAt);
        AgentAction proposedAction = insertAction(oldRun.getId(), oldConversation.getId(), teacherId,
                "EXECUTABLE", "PROPOSED", "STUDENT_UPDATE");

        // 未到期会话及其消息、仍 RUNNING 的旧 run、另一教师未到期数据都不应被动
        AgentConversation freshConversation = insertConversation(TEACHER_B, "admin");
        AgentMessage freshMessage = new AgentMessage();
        freshMessage.setConversationId(freshConversation.getId());
        freshMessage.setTeacherId(TEACHER_B);
        freshMessage.setRole("USER");
        freshMessage.setContent("未到期应保留");
        freshMessage.setMetaJson("{\"keep\":true}");
        freshMessage.setCreatedAt(now);
        messageMapper.insert(freshMessage);
        AgentRun oldRunningRun = insertRun(freshConversation.getId(), TEACHER_B, "RUNNING");
        AgentRun runningUpdate = new AgentRun();
        runningUpdate.setId(oldRunningRun.getId());
        runningUpdate.setCreatedAt(old.minusDays(5));
        runMapper.updateById(runningUpdate);

        AgentRetentionJob.PurgeResult result = retentionJob.purge(now.minusDays(30));
        assertEquals(1, result.conversations());
        assertEquals(1, result.messages());
        assertEquals(1, result.runs());
        assertEquals(1, result.events());
        assertEquals(1, result.toolCalls());
        assertEquals(1, result.actions());

        AgentConversation purgedConversation = conversationMapper.selectById(oldConversation.getId());
        assertEquals("", purgedConversation.getTitle());
        assertTrue(purgedConversation.getSummary() == null);
        assertTrue(purgedConversation.getSummaryUntilMessageId() == null);
        assertTrue(purgedConversation.getSummaryUpdatedAt() == null);
        assertNotNull(purgedConversation.getPurgedAt());
        AgentMessage purgedMessage = messageMapper.selectById(oldMessage.getId());
        assertEquals("", purgedMessage.getContent());
        assertTrue(purgedMessage.getMetaJson() == null);
        assertEquals(teacherId, purgedMessage.getTeacherId(), "最小元数据（所有者/会话/角色）仍保留");
        AgentRun purgedRun = runMapper.selectById(oldRun.getId());
        assertEquals("AGENT_MODEL_UNAVAILABLE", purgedRun.getErrorCode());
        assertTrue(purgedRun.getContextJson() == null);
        assertTrue(purgedRun.getErrorMessage() == null);
        assertTrue(eventMapper.selectAfter(oldRun.getId(), 0).isEmpty());
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM css_agent_tool_call WHERE run_id = ?",
                Integer.class, oldRun.getId()));
        AgentAction purgedAction = actionMapper.selectById(terminalAction.getId());
        assertEquals("SUCCEEDED", purgedAction.getStatus());
        assertEquals(retainedTrace, purgedAction.getTraceId());
        assertEquals("keep-digest", purgedAction.getImpactDigest());
        assertTrue(purgedAction.getPayloadJson() == null);
        assertTrue(purgedAction.getPreviewJson() == null);
        assertTrue(purgedAction.getResultJson() == null);
        assertTrue(purgedAction.getErrorMessage() == null);
        List<Map<String, Object>> retainedAudit = jdbcTemplate.queryForList(
                "SELECT l.id AS log_id, a.id AS action_id, a.run_id, a.teacher_id, a.kind, a.status "
                        + "FROM css_operation_log l JOIN css_agent_action a ON a.trace_id = l.trace_id "
                        + "WHERE l.teacher_id = ? AND l.trace_id = ?", teacherId, retainedTrace);
        assertEquals(1, retainedAudit.size(), "清理不得删除 operation_log，trace_id 必须仍能定位唯一动作");
        Map<String, Object> auditRow = retainedAudit.get(0);
        assertNotNull(auditRow.get("log_id"));
        assertEquals(terminalAction.getId(), ((Number) auditRow.get("action_id")).longValue());
        assertEquals(oldRun.getId(), ((Number) auditRow.get("run_id")).longValue());
        assertEquals(teacherId, ((Number) auditRow.get("teacher_id")).longValue());
        assertEquals("STUDENT_UPDATE", auditRow.get("kind"));
        assertEquals("SUCCEEDED", auditRow.get("status"));
        assertEquals(confirmedAt, jdbcTemplate.queryForObject(
                "SELECT a.confirmed_at FROM css_operation_log l JOIN css_agent_action a ON a.trace_id = l.trace_id "
                        + "WHERE l.teacher_id = ? AND l.trace_id = ?", LocalDateTime.class, teacherId, retainedTrace));
        AgentAction keptProposed = actionMapper.selectById(proposedAction.getId());
        assertEquals("PROPOSED", keptProposed.getStatus());
        assertEquals("{}", keptProposed.getPayloadJson(), "PROPOSED 动作原文在有效期内不得清理");
        AgentConversation untouchedConversation = conversationMapper.selectById(freshConversation.getId());
        assertEquals("W2 SSE 测试会话", untouchedConversation.getTitle());
        assertTrue(untouchedConversation.getPurgedAt() == null);
        AgentMessage untouchedMessage = messageMapper.selectById(freshMessage.getId());
        assertEquals("未到期应保留", untouchedMessage.getContent());
        assertTrue(untouchedMessage.getMetaJson() != null);
        AgentRun untouchedRunning = runMapper.selectById(oldRunningRun.getId());
        assertEquals("RUNNING", untouchedRunning.getStatus());
        assertEquals("{}", untouchedRunning.getContextJson());

        // 幂等：再次执行不重复计数/不破坏数据
        AgentRetentionJob.PurgeResult second = retentionJob.purge(now.minusDays(30));
        assertEquals(0, second.conversations());
        assertEquals(0, second.messages());
        assertEquals(0, second.runs());
        assertEquals(0, second.events());
        assertEquals(0, second.toolCalls());
        assertEquals(0, second.actions());
    }

    @AfterEach
    void tearDown() {
        cleaner.cleanByTeacher(TEACHER_A);
        cleaner.cleanByTeacher(TEACHER_B);
    }

    @Test
    void statusReturnsAreaToolsAndLimitsAndRejectsBadArea() throws Exception {
        mockMvc.perform(post("/api/agent/status").header("X-Source-Client", "web-admin").param("area", "admin").header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.modelConfigured").value(true))
                .andExpect(jsonPath("$.data.area").value("admin"))
                .andExpect(jsonPath("$.data.tools.length()").value(org.hamcrest.Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.data.limits.maxMessageChars").value(agentProperties.getMaxMessageChars()));

        mockMvc.perform(post("/api/agent/status").header("X-Source-Client", "web-admin").param("area", "unknown").header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001));
        mockMvc.perform(post("/api/agent/status").header("X-Source-Client", "web-admin").param("area", "admin"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void exhaustedDailyRunAndTokenQuotasRejectBeforeEnqueueAndNeverCallModel() throws Exception {
        long teacherId = TEACHER_A;
        int originalRunQuota = agentProperties.getDailyRunQuota();
        int originalTokenQuota = agentProperties.getDailyTokenQuota();
        try {
            int permitsBefore = capacityLimiter.availablePermits();
            agentProperties.setDailyRunQuota(0);
            mockMvc.perform(post("/api/agent/runs")
                            .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                            .header("X-Source-Client", "web-admin")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"area\":\"admin\",\"message\":\"配额用尽\",\"clientRequestId\":\"w2-quota-run-"
                                    + UUID.randomUUID() + "\",\"context\":{}}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(42403));
            assertEquals(0, countRuns(teacherId));
            assertEquals(permitsBefore, capacityLimiter.availablePermits(), "配额拒绝不得占用运行/排队容量");
            verify(modelClient, never()).complete(any());
            verify(toolExecutor, never()).execute(any(AgentToolContext.class), any(ToolCall.class));

            // 恢复运行次数配额，构造今日已消耗 token，超过每日 token 配额时同样在创建前拒绝
            agentProperties.setDailyRunQuota(originalRunQuota);
            AgentConversation conversation = insertConversation(teacherId, "admin");
            AgentRun used = insertRun(conversation.getId(), teacherId, "COMPLETED");
            AgentRun usage = new AgentRun();
            usage.setId(used.getId());
            usage.setPromptTokens(300);
            usage.setCompletionTokens(200);
            usage.setTotalTokens(500);
            usage.setModelCalls(1);
            runMapper.updateById(usage);
            agentProperties.setDailyTokenQuota(499);
            mockMvc.perform(post("/api/agent/runs")
                            .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                            .header("X-Source-Client", "web-admin")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"area\":\"admin\",\"message\":\"token 配额用尽\",\"clientRequestId\":\"w2-quota-token-"
                                    + UUID.randomUUID() + "\",\"context\":{}}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(42403));
            assertEquals(1, countRuns(teacherId), "token 配额拒绝不得新增 run");
            assertEquals(permitsBefore, capacityLimiter.availablePermits());
            verify(modelClient, never()).complete(any());
            verify(toolExecutor, never()).execute(any(AgentToolContext.class), any(ToolCall.class));
        } finally {
            agentProperties.setDailyRunQuota(originalRunQuota);
            agentProperties.setDailyTokenQuota(originalTokenQuota);
        }
    }

    @Test
    void teacherConcurrentRunQuotaRejectsNewConversationWithoutModelCallOrCapacityLeak() throws Exception {
        long teacherId = TEACHER_A;
        AgentConversation conversation = insertConversation(teacherId, "admin");
        insertRun(conversation.getId(), teacherId, "RUNNING");
        int permitsBefore = capacityLimiter.availablePermits();
        mockMvc.perform(post("/api/agent/runs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"area\":\"admin\",\"message\":\"并发配额已满\",\"clientRequestId\":\"w2-quota-concurrent-"
                                + UUID.randomUUID() + "\",\"context\":{}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(42402));
        assertEquals(1, countRuns(teacherId), "并发配额拒绝不得新增 run");
        assertEquals(permitsBefore, capacityLimiter.availablePermits());
        verify(modelClient, never()).complete(any());
        verify(toolExecutor, never()).execute(any(AgentToolContext.class), any(ToolCall.class));
    }

    @Test
    void startupRecoveryFailsLegacyRunningRunWithoutReplayAndKeepsHistoryAndValidProposedAction() throws Exception {
        long teacherId = TEACHER_A;
        AgentConversation conversation = insertConversation(teacherId, "admin");
        AgentRun previous = insertRun(conversation.getId(), teacherId, "COMPLETED");
        insertMessage(conversation.getId(), previous.getId(), teacherId, "USER", "上次问题");
        insertMessage(conversation.getId(), previous.getId(), teacherId, "ASSISTANT", "上次回答");
        AgentRun legacy = insertRun(conversation.getId(), teacherId, "RUNNING");
        AgentRun usage = new AgentRun();
        usage.setId(legacy.getId());
        usage.setReservedTokens(77);
        usage.setPromptTokens(30);
        usage.setCompletionTokens(20);
        usage.setTotalTokens(50);
        usage.setModelCalls(1);
        usage.setStepCount(1);
        runMapper.updateById(usage);
        insertMessage(conversation.getId(), legacy.getId(), teacherId, "USER", "重启前正在处理的遗留问题");
        ObjectNode started = objectMapper.createObjectNode();
        started.put("conversationId", conversation.getId());
        started.put("area", "admin");
        started.put("status", "RUNNING");
        started.put("startedAt", "2026-12-23 15:00:00");
        eventService.append(legacy.getId(), "run.started", started);
        AgentAction proposed = insertAction(legacy.getId(), conversation.getId(), teacherId,
                "EXECUTABLE", "PROPOSED", "STUDENT_UPDATE");
        int messagesBefore = countMessages(conversation.getId());

        int recovered = runRecovery.failInterruptedRuns();

        assertEquals(1, recovered);
        AgentRun finished = runMapper.selectById(legacy.getId());
        assertEquals("FAILED", finished.getStatus());
        assertEquals("AGENT_RUN_INTERRUPTED", finished.getErrorCode());
        assertNotNull(finished.getErrorMessage());
        assertNotNull(finished.getFinishedAt());
        assertEquals(0, finished.getReservedTokens(), "恢复必须清零预留 token");
        assertEquals(50, finished.getTotalTokens(), "已记录用量保留为审计字段");
        assertEquals(1, finished.getStepCount());
        assertTrue(finished.getFinalMessageId() == null);
        verify(modelClient, never()).complete(any());
        verify(toolExecutor, never()).execute(any(AgentToolContext.class), any(ToolCall.class));

        List<AgentRunEvent> events = eventMapper.selectAfter(legacy.getId(), 0);
        assertEquals(List.of("run.started", "run.failed"),
                events.stream().map(AgentRunEvent::getEventType).toList());
        JsonNode failed = objectMapper.readTree(events.get(1).getPayloadJson());
        assertEquals("FAILED", failed.path("status").asText());
        assertEquals("AGENT_RUN_INTERRUPTED", failed.path("errorCode").asText());
        assertTrue(failed.path("message").isTextual() && !failed.path("message").asText().isBlank());
        assertTrue(failed.path("finishedAt").isTextual());
        assertEquals(messagesBefore, countMessages(conversation.getId()), "恢复不得重放/追加模型消息");

        // 有效 PROPOSED 动作不被恢复修改；历史消息和动作仍可查询
        mockMvc.perform(post("/api/agent/runs/{id}", legacy.getId()).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.run.status").value("FAILED"))
                .andExpect(jsonPath("$.data.run.errorCode").value("AGENT_RUN_INTERRUPTED"))
                .andExpect(jsonPath("$.data.assistantMessage").value(nullValue()))
                .andExpect(jsonPath("$.data.actions.length()").value(1))
                .andExpect(jsonPath("$.data.actions[0].id").value(proposed.getId()))
                .andExpect(jsonPath("$.data.actions[0].status").value("PROPOSED"));
        mockMvc.perform(post("/api/agent/actions/{id}", proposed.getId()).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("PROPOSED"))
                .andExpect(jsonPath("$.data.id").value(proposed.getId()));
        mockMvc.perform(post("/api/agent/conversations/{id}", conversation.getId()).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.messages.total").value(3))
                .andExpect(jsonPath("$.data.messages.list[0].content").value("上次问题"))
                .andExpect(jsonPath("$.data.messages.list[1].content").value("上次回答"))
                .andExpect(jsonPath("$.data.messages.list[2].content").value("重启前正在处理的遗留问题"))
                .andExpect(jsonPath("$.data.actions.total").value(1))
                .andExpect(jsonPath("$.data.runs[0].id").value(legacy.getId()))
                .andExpect(jsonPath("$.data.runs[0].status").value("FAILED"));

        // 再跑一次恢复入口：已非 RUNNING 的 run 不被重复追加事件
        assertEquals(0, runRecovery.failInterruptedRuns());
        assertEquals(2, eventMapper.selectAfter(legacy.getId(), 0).size());
    }

    @Test
    void textRunCompletesPersistsAssignedMessageAndOrderedEvents() throws Exception {
        when(modelClient.complete(any())).thenReturn(new AgentModelResponse(
                "这是测试回答：12月共有 3 个课程。", List.of(), "stop", AgentModelUsage.of(100, 20, 120)));
        String requestId = "w2-text-" + UUID.randomUUID();
        String body = "{\"area\":\"admin\",\"message\":\"本月有多少课程？\",\"clientRequestId\":\"" + requestId + "\",\"context\":{}}";

        MvcResult created = mockMvc.perform(post("/api/agent/runs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.status").value("RUNNING"))
                .andReturn();
        long runId = objectMapper.readTree(created.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("runId").asLong();
        long conversationId = objectMapper.readTree(created.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("conversationId").asLong();

        JsonNode detail = awaitFinished(runId, TEACHER_A, 10000);
        assertEquals("COMPLETED", detail.path("data").path("run").path("status").asText());
        assertEquals("这是测试回答：12月共有 3 个课程。", detail.path("data").path("assistantMessage").path("content").asText());
        assertEquals(120, detail.path("data").path("run").path("usage").path("totalTokens").asInt());
        assertEquals(1, detail.path("data").path("run").path("usage").path("modelCalls").asInt());
        assertEquals(1, detail.path("data").path("run").path("stepCount").asInt());
        assertEquals(0, detail.path("data").path("actions").size());

        List<AgentRunEvent> events = eventMapper.selectAfter(runId, 0);
        assertEquals(List.of("run.started", "message.completed", "run.completed"),
                events.stream().map(AgentRunEvent::getEventType).toList());
        assertEquals(List.of(1, 2, 3), events.stream().map(AgentRunEvent::getSeq).toList());
        assertEquals(runId, events.get(2).getRunId());
        JsonNode completedPayload = objectMapper.readTree(events.get(2).getPayloadJson());
        assertEquals("COMPLETED", completedPayload.path("status").asText());
        assertEquals(120, completedPayload.path("usage").path("totalTokens").asInt());
        assertEquals(0, completedPayload.path("actionId").asInt());

        // 会话详情：当前页消息按时间升序（USER 在前，ASSISTANT 在后）；replay 不改变数据
        mockMvc.perform(post("/api/agent/conversations/{id}", conversationId).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.messages.list[0].role").value("USER"))
                .andExpect(jsonPath("$.data.messages.list[1].role").value("ASSISTANT"))
                .andExpect(jsonPath("$.data.messages.list[1].id").value(detail.path("data").path("assistantMessage").path("id").asLong()))
                .andExpect(jsonPath("$.data.runs[0].id").value(runId));

        // 同 clientRequestId + 同请求体：幂等返回同一 run，不新增轮次/消息
        mockMvc.perform(post("/api/agent/runs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.runId").value(runId))
                .andExpect(jsonPath("$.data.conversationId").value(conversationId));

        // 同 clientRequestId + 不同请求体：冲突 42412
        mockMvc.perform(post("/api/agent/runs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"area\":\"admin\",\"message\":\"不同的问题\",\"clientRequestId\":\"" + requestId + "\",\"context\":{}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(42412));

        // 同会话区域错配 42413；未知顶层字段 40001；没有写客户端头 40003
        mockMvc.perform(post("/api/agent/runs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"conversationId\":" + conversationId + ",\"area\":\"workbench\",\"message\":\"越区\",\"clientRequestId\":\"w2-area-" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(42413));
        mockMvc.perform(post("/api/agent/runs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"area\":\"admin\",\"message\":\"x\",\"clientRequestId\":\"w2-extra-" + UUID.randomUUID() + "\",\"unexpected\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001));
        mockMvc.perform(post("/api/agent/runs")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40003));

        // 归属隔离：其他教师看不到该 run / 会话 / 动作
        mockMvc.perform(post("/api/agent/runs/{id}", runId).header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_B)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40401));
        mockMvc.perform(post("/api/agent/conversations/{id}", conversationId).header("X-Source-Client", "web-admin").header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_B)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40401));

        // 确认接口严格拒绝未知字段（未创建任何动作也先命中参数校验）
        mockMvc.perform(post("/api/agent/actions/{id}/confirm", 1L)
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A))
                        .header("X-Source-Client", "web-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedRevision\":\"r1\",\"change\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    void sseReplaysLiveEventsHeartbeatsAndClosesOnTerminalEvent() throws Exception {
        long teacherId = TEACHER_A;
        AgentConversation conversation = insertConversation(teacherId, "admin");
        AgentRun run = insertRun(conversation.getId(), teacherId, "RUNNING");
        ObjectNode p1 = objectMapper.createObjectNode();
        p1.put("conversationId", conversation.getId());
        p1.put("area", "admin");
        p1.put("status", "RUNNING");
        p1.put("startedAt", "2026-12-23 10:00:00");
        eventService.append(run.getId(), "run.started", p1);

        MvcResult first = mockMvc.perform(post("/api/agent/runs/{id}/events", run.getId()).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isOk())
                .andExpect(request().asyncStarted())
                .andReturn();
        assertTrue(first.getResponse().getContentType() != null
                && first.getResponse().getContentType().startsWith("text/event-stream"));
        assertTrue(first.getResponse().getHeader("Cache-Control").contains("no-cache"));
        assertEquals("no", first.getResponse().getHeader("X-Accel-Buffering"));
        assertTrue(first.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("event:run.started"));
        assertTrue(first.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("\"seq\":1"));
        assertEquals(1, eventStreamService.activeSubscriberCount(run.getId()));

        ObjectNode p2 = objectMapper.createObjectNode();
        p2.put("toolCallId", 99);
        p2.put("toolName", "student_search");
        p2.put("toolGroup", "STUDENT");
        p2.put("toolType", "READ_ONLY");
        p2.put("step", 1);
        eventService.append(run.getId(), "tool.started", p2);
        assertTrue(first.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("event:tool.started"));

        eventStreamService.heartbeat();
        String afterHeartbeat = first.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(afterHeartbeat.contains(": heartbeat") || afterHeartbeat.contains(":heartbeat"),
                "心跳应为 SSE 注释行且不带 id/event");

        ObjectNode completed = objectMapper.createObjectNode();
        completed.put("status", "COMPLETED");
        completed.put("finishedAt", "2026-12-23 10:00:01");
        completed.putNull("finalMessageId");
        completed.putNull("actionId");
        completed.putObject("usage").put("promptTokens", 0).put("completionTokens", 0)
                .put("totalTokens", 0).put("modelCalls", 0);
        eventService.append(run.getId(), "run.completed", completed);

        // 终态事件后连接关闭、活跃订阅清空
        assertEquals(0, eventStreamService.activeSubscriberCount(run.getId()));
        String all = first.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(all.contains("event:run.completed") && all.contains("\"seq\":3"), "订阅者应收到终态事件 seq=3");
        int firstSeq = all.indexOf("\"seq\":1");
        int secondSeq = all.indexOf("\"seq\":2");
        int thirdSeq = all.indexOf("\"seq\":3");
        assertTrue(firstSeq >= 0 && firstSeq < secondSeq && secondSeq < thirdSeq, "事件按 seq 递增且不重复");

        // 落库终态（模拟 worker 已写 run 行）后用 Last-Event-ID 重连：只补 >1 的事件，且流立即结束
        AgentRun finished = new AgentRun();
        finished.setId(run.getId());
        finished.setStatus("COMPLETED");
        finished.setFinishedAt(LocalDateTime.now());
        runMapper.updateById(finished);

        MvcResult replay = mockMvc.perform(post("/api/agent/runs/{id}/events", run.getId()).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .header("Last-Event-ID", "1")
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andReturn();
        // MockMvc 的 asyncDispatch 会重新走安全过滤链（测试线程无 SecurityContext），这里直接读取已写出的响应体
        String replayed = replay.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(replayed.contains("event:tool.started"));
        assertTrue(replayed.contains("event:run.completed"));
        assertFalse(replayed.contains("event:run.started"), "Last-Event-ID=1 不应重发 seq=1");
        assertFalse(replayed.contains("\"seq\":1"));
        assertEquals(0, eventStreamService.activeSubscriberCount(run.getId()));

        // 非归属教师：在建立事件流前返回普通 JSON 40401（不是 SSE 流）
        mockMvc.perform(post("/api/agent/runs/{id}/events", run.getId()).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_B))
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40401));
        // 非法 Last-Event-ID：40001
        mockMvc.perform(post("/api/agent/runs/{id}/events", run.getId()).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .header("Last-Event-ID", "abc")
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(40001));
        // 未认证：由安全过滤链返回 401
        mockMvc.perform(post("/api/agent/runs/{id}/events", run.getId()).header("X-Source-Client", "web-admin").accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void sseRejectsSubscriberOverLimitWithAgentRunBusy() throws Exception {
        long teacherId = TEACHER_A;
        AgentConversation conversation = insertConversation(teacherId, "admin");
        AgentRun run = insertRun(conversation.getId(), teacherId, "RUNNING");
        int max = agentProperties.getMaxSseSubscribersPerRun();
        List<MvcResult> results = new ArrayList<>();
        for (int i = 0; i < max; i++) {
            results.add(mockMvc.perform(post("/api/agent/runs/{id}/events", run.getId()).header("X-Source-Client", "web-admin")
                            .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                            .accept(MediaType.TEXT_EVENT_STREAM))
                    .andExpect(request().asyncStarted()).andReturn());
        }
        mockMvc.perform(post("/api/agent/runs/{id}/events", run.getId()).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(42402));
        eventStreamService.closeRun(run.getId());
        assertEquals(0, eventStreamService.activeSubscriberCount(run.getId()));
    }

    private AgentConversation insertConversation(long teacherId, String area) {
        AgentConversation conversation = new AgentConversation();
        conversation.setTeacherId(teacherId);
        conversation.setArea(area);
        conversation.setTitle("W2 SSE 测试会话");
        conversation.setCreatedAt(LocalDateTime.now());
        conversation.setUpdatedAt(LocalDateTime.now());
        conversationMapper.insert(conversation);
        assertNotNull(conversation.getId());
        return conversation;
    }

    private AgentRun insertRun(Long conversationId, long teacherId, String status) {
        AgentRun run = new AgentRun();
        run.setConversationId(conversationId);
        run.setTeacherId(teacherId);
        run.setArea("admin");
        run.setStatus(status);
        run.setClientRequestId("sse-" + UUID.randomUUID());
        run.setContextJson("{}");
        run.setModel("fake-model");
        run.setPromptVersion(agentProperties.getPromptVersion());
        run.setToolSchemaVersion(agentProperties.getToolSchemaVersion());
        run.setPromptTokens(0);
        run.setCompletionTokens(0);
        run.setTotalTokens(0);
        run.setReservedTokens(0);
        run.setModelCalls(0);
        run.setStepCount(0);
        run.setCancelRequested(false);
        LocalDateTime now = LocalDateTime.now();
        run.setStartedAt(now);
        run.setCreatedAt(now);
        run.setUpdatedAt(now);
        runMapper.insert(run);
        assertNotNull(run.getId());
        return run;
    }

    private AgentAction insertAction(Long runId, Long conversationId, long teacherId, String mode, String status,
                                     String kind) {
        AgentAction action = new AgentAction();
        action.setRunId(runId);
        action.setConversationId(conversationId);
        action.setTeacherId(teacherId);
        action.setArea("admin");
        action.setMode(mode);
        action.setKind(kind);
        action.setTargetType("STUDENT");
        action.setTargetId(1L);
        action.setPayloadJson("{}");
        action.setPreviewJson("{}");
        action.setRevision("rev-1");
        action.setImpactDigest("digest-1");
        action.setStatus(status);
        action.setExpiresAt(LocalDateTime.now().plusMinutes(10));
        action.setTraceId("trace-w2-test");
        action.setCreatedAt(LocalDateTime.now());
        actionMapper.insert(action);
        assertNotNull(action.getId());
        return action;
    }

    private void insertMessage(Long conversationId, Long runId, long teacherId, String role, String content) {
        AgentMessage message = new AgentMessage();
        message.setConversationId(conversationId);
        message.setRunId(runId);
        message.setTeacherId(teacherId);
        message.setRole(role);
        message.setContent(content);
        message.setCreatedAt(LocalDateTime.now());
        messageMapper.insert(message);
    }

    private int countRuns(long teacherId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_agent_run WHERE teacher_id = ?", Integer.class, teacherId);
        return count == null ? 0 : count;
    }

    private int countMessages(Long conversationId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_agent_message WHERE conversation_id = ?", Integer.class, conversationId);
        return count == null ? 0 : count;
    }

    private JsonNode awaitFinished(long runId, long teacherId, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        String last = null;
        while (System.currentTimeMillis() < deadline) {
            MvcResult result = mockMvc.perform(post("/api/agent/runs/{id}", runId).header("X-Source-Client", "web-admin")
                            .header(HttpHeaders.AUTHORIZATION, bearer(teacherId)))
                    .andExpect(status().isOk()).andReturn();
            last = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
            JsonNode root = objectMapper.readTree(last);
            assertEquals(0, root.path("code").asInt(), "run detail error: " + last);
            String status = root.path("data").path("run").path("status").asText();
            if (!"RUNNING".equals(status)) {
                return root;
            }
            Thread.sleep(30);
        }
        throw new AssertionError("assistant run did not finish within " + timeoutMs + "ms: " + last);
    }

    private String completeAsync(MvcResult result) throws Exception {
        if (result.getRequest().isAsyncStarted()) {
            result = mockMvc.perform(asyncDispatch(result)).andExpect(status().isOk()).andReturn();
        }
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String bearer(long teacherId) {
        return "Bearer " + jwtTokenProvider.generate(teacherId, PHONE);
    }
}
