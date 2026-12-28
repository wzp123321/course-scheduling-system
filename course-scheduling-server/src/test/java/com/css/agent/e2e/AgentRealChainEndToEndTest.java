package com.css.agent.e2e;

import com.css.agent.action.AgentActionConfirmService;
import com.css.agent.action.AgentActionCreator;
import com.css.agent.action.AgentActionService;
import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentAction;
import com.css.agent.entity.AgentRunEvent;
import com.css.agent.mapper.AgentActionMapper;
import com.css.agent.mapper.AgentRunEventMapper;
import com.css.agent.model.AgentModelClient;
import com.css.agent.model.AgentModelRequest;
import com.css.agent.model.AgentModelResponse;
import com.css.agent.model.AgentModelToolCall;
import com.css.agent.model.AgentModelUsage;
import com.css.agent.support.AgentTestDataCleaner;
import com.css.agent.tool.AgentToolCallExecutor;
import com.css.agent.tool.AgentToolRegistry;
import com.css.billing.entity.Bill;
import com.css.billing.mapper.BillMapper;
import com.css.billing.service.BillService;
import com.css.common.util.DateTimeUtil;
import com.css.student.entity.Student;
import com.css.student.mapper.StudentMapper;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * W3 真实全链路端到端集成测试（独立库 course_scheduling_test_w3_e2e，不使用其他 lane 的测试库）。
 *
 * <p>只有模型客户端 {@link AgentModelClient} 是脚本化的假实现（返回一个真实的
 * {@code prepare_bill_mark_paid} tool_call）；其余全部走 Spring 容器里的真实 bean：</p>
 * <pre>
 * MockMvc POST /api/agent/runs（真实 JWT / X-Source-Client / 参数校验）
 *   → 真实 AgentRunService 创建 run 并异步 dispatch（真实线程池 / AgentRunWorker）
 *   → 真实 AgentRunLoop 组装 prompt/tools 并调用脚本模型
 *   → 真实 AgentToolCallExecutor（鉴权 / JSON Schema 校验 / 审计 / 结果整形）
 *   → 真实 PrepareActionToolProvider + AgentActionCreator（落 agent_action=PROPOSED 与 preview）
 *   → 真实 run.waiting_confirmation 事件
 * MockMvc POST /api/agent/actions/{id}/confirm（body 仅 expectedRevision）
 *   → 真实 AgentActionConfirmService → 真实事务执行 → 真实 BillService.markPaid
 *   → 真实 operation_log（trace_id/source_client）与 ACTION_RESULT 消息 → 动作 SUCCEEDED
 * 同一 actionId + expectedRevision 再次 HTTP confirm → 幂等，不重复写业务/日志/消息。
 * </pre>
 */
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/course_scheduling_test_w3_e2e?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true",
        "app.agent.enabled=true",
        "app.agent.base-url=https://api.example.com/v1",
        "app.agent.api-key=sk-w3-real-chain-test-fake",
        "app.agent.model=fake-model",
        "app.agent.allowed-base-urls=https://api.example.com/v1",
        "app.agent.retry-backoff-ms=0",
        "app.agent.heartbeat-ms=60000"
})
class AgentRealChainEndToEndTest extends AbstractApiTest {

    private static final long TEACHER = 990001L;
    private static final String PHONE = "13800099001";
    private static final String STUDENT_NAME = "W3链路收费学生";
    private static final String BILL_MONTH = "2026-12";
    private static final int BILL_TOTAL = 20000;
    private static final String TOOL_NAME = "prepare_bill_mark_paid";
    private static final String MODEL_CALL_ID = "call_w3_bill_paid_1";
    private static final String USER_MESSAGE = "请把这张未收收费单标记为已收";
    private static final String SOURCE_ADMIN = "web-admin";
    /** 确认请求故意带另一个合法写端：它只证明写请求来源，不得改变动作执行来源（详设 §5.6）。 */
    private static final String SOURCE_CONFIRM_HEADER = "web-workbench";
    private static final long AWAIT_MS = 20_000L;

    /** 唯一的测试替身：只替代外部模型，绝不替代工具执行器/动作或业务 Service。 */
    @MockBean
    private AgentModelClient modelClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private AgentTestDataCleaner cleaner;
    @Autowired
    private StudentMapper studentMapper;
    @Autowired
    private BillMapper billMapper;
    @Autowired
    private AgentActionMapper actionMapper;
    @Autowired
    private AgentRunEventMapper eventMapper;
    @Autowired
    private AgentProperties agentProperties;
    @Autowired
    private AgentToolCallExecutor toolExecutor;
    @Autowired
    private AgentToolRegistry toolRegistry;
    @Autowired
    private AgentActionCreator actionCreator;
    @Autowired
    private AgentActionConfirmService confirmService;
    @Autowired
    private AgentActionService actionService;
    @Autowired
    private BillService billService;

    private Long studentId;
    private Long billId;
    private String paidDate;

    @BeforeEach
    void setUp() {
        reset(modelClient);
        // 接口 default 流式重载在 Mockito mock 上不会自动执行，模拟真实实现委托非流式 stub
        doAnswer(inv -> modelClient.complete(inv.getArgument(0)))
                .when(modelClient).complete(any(), any());
        jdbcTemplate.update("INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city) "
                + "VALUES (?, ?, 'x', 'W3链路测试教师', '')", TEACHER, PHONE);
        cleanData();

        Student student = new Student();
        student.setName(STUDENT_NAME);
        student.setGender("UNKNOWN");
        student.setGradeCode("PRIMARY_3");
        student.setStatus("ACTIVE");
        studentMapper.insert(student);
        studentId = student.getId();
        assertNotNull(studentId, "fixture student 必须落库");

        Bill bill = new Bill();
        bill.setTeacherId(TEACHER);
        bill.setStudentId(studentId);
        bill.setMonth(BILL_MONTH);
        bill.setTotalAmount(BILL_TOTAL);
        bill.setStatus("UNPAID");
        bill.setRemark("");
        billMapper.insert(bill);
        billId = bill.getId();
        assertNotNull(billId, "fixture bill 必须落库");

        // 显式给收款日期（今天），让 preview 与确认重算使用同一确定值，避免跨日默认值导致 digest 漂移。
        paidDate = DateTimeUtil.today().toString();
    }

    @AfterEach
    void tearDown() {
        cleanData();
    }

    private void cleanData() {
        cleaner.cleanByTeacher(TEACHER);
        jdbcTemplate.update("DELETE FROM css_operation_log WHERE teacher_id = ?", TEACHER);
        jdbcTemplate.update("DELETE FROM css_bill WHERE teacher_id = ?", TEACHER);
        jdbcTemplate.update("DELETE FROM css_student WHERE name = ?", STUDENT_NAME);
    }

    @Test
    @Timeout(120)
    void httpRunRealRuntimeToolExecutorAndConfirmWriteBillPaidLogAndActionResultExactlyOnce() throws Exception {
        // ---------- 0. 真实 bean 校验：只有模型是 mock，其余链路 bean 都是真的 Spring bean ----------
        assertTrue(mockingDetails(modelClient).isMock(), "仅模型客户端应为 mock");
        assertFalse(mockingDetails(toolExecutor).isMock(), "AgentToolCallExecutor 不得被 mock");
        assertFalse(mockingDetails(toolRegistry).isMock(), "AgentToolRegistry 不得被 mock");
        assertFalse(mockingDetails(actionCreator).isMock(), "AgentActionCreator 不得被 mock");
        assertFalse(mockingDetails(confirmService).isMock(), "AgentActionConfirmService 不得被 mock");
        assertFalse(mockingDetails(actionService).isMock(), "AgentActionService 不得被 mock");
        assertFalse(mockingDetails(billService).isMock(), "BillService 不得被 mock");

        // ---------- 1. 脚本模型：第一次响应是一个真实的 prepare tool_call（参数按真实 Schema） ----------
        ObjectNode args = objectMapper.createObjectNode();
        args.put("billId", billId);
        args.put("paidDate", paidDate);
        when(modelClient.complete(any())).thenReturn(new AgentModelResponse(
                null,
                List.of(new AgentModelToolCall(MODEL_CALL_ID, TOOL_NAME, args.toString())),
                "tool_calls",
                AgentModelUsage.of(120, 40, 160)));

        String clientRequestId = "w3-realchain-" + UUID.randomUUID();
        ObjectNode body = objectMapper.createObjectNode();
        body.put("area", "admin");
        body.put("message", USER_MESSAGE);
        body.put("clientRequestId", clientRequestId);
        body.putObject("context");

        // ---------- 2. 真实 HTTP 创建 run（Bearer JWT + 写来源头），异步 worker 真实执行 ----------
        MvcResult createdResult = mockMvc.perform(post("/api/agent/runs")
                        .header(HttpHeaders.AUTHORIZATION, bearer())
                        .header("X-Source-Client", SOURCE_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andReturn();
        JsonNode created = jsonOf(createdResult);
        assertEquals(0, created.path("code").asInt(), "POST /runs failed: " + created);
        long runId = created.path("data").path("runId").asLong();
        long conversationId = created.path("data").path("conversationId").asLong();
        assertTrue(runId > 0 && conversationId > 0, "runId/conversationId 必须由真实创建接口返回");

        JsonNode detail = awaitWaitingConfirmation(runId, AWAIT_MS);
        JsonNode runNode = detail.path("data").path("run");
        assertEquals("WAITING_CONFIRMATION", runNode.path("status").asText());
        assertEquals(1, runNode.path("usage").path("modelCalls").asInt(), "真实 AgentRunLoop 结算模型用量");
        assertEquals(160, runNode.path("usage").path("totalTokens").asInt());
        JsonNode actionsNode = detail.path("data").path("actions");
        assertEquals(1, actionsNode.size(), "一个 run 只生成一个 PROPOSED 动作: " + detail);
        long actionId = actionsNode.get(0).path("id").asLong();
        assertTrue(actionId > 0);
        assertEquals("PROPOSED", actionsNode.get(0).path("status").asText());
        assertEquals("EXECUTABLE", actionsNode.get(0).path("mode").asText());
        assertEquals("BILL_MARK_PAID", actionsNode.get(0).path("kind").asText());

        // 模型请求确实由真实 AgentRunLoop 组装：带本区域工具 schema（含 prepare_bill_mark_paid）与用户消息。
        ArgumentCaptor<AgentModelRequest> modelRequest = ArgumentCaptor.forClass(AgentModelRequest.class);
        verify(modelClient, times(1)).complete(modelRequest.capture());
        AgentModelRequest sent = modelRequest.getValue();
        assertEquals(agentProperties.getModel(), sent.model());
        assertTrue(sent.tools().stream().anyMatch(t -> TOOL_NAME.equals(t.name())),
                "真实 runtime 必须把 prepare_bill_mark_paid 的 schema 提供给模型");
        assertTrue(sent.messages().stream().anyMatch(m -> "user".equals(m.role())
                        && m.content() != null && m.content().contains(USER_MESSAGE)),
                "真实 prompt 必须带本次用户消息");

        // ---------- 3. 确认前的数据库证据：真实 executor 审计 + 真实 creator 生成的动作/事件 ----------
        Map<String, Object> toolCall = jdbcTemplate.queryForMap(
                "SELECT id, provider_call_id, tool_name, tool_type, tool_group, status, error_code, "
                        + "arguments_digest, duration_ms, finished_at FROM css_agent_tool_call WHERE run_id = ?", runId);
        assertEquals(MODEL_CALL_ID, toolCall.get("provider_call_id"));
        assertEquals(TOOL_NAME, toolCall.get("tool_name"));
        assertEquals("PREPARE", toolCall.get("tool_type"));
        assertEquals("FINANCE", toolCall.get("tool_group"));
        assertEquals("SUCCEEDED", toolCall.get("status"), "真实 executor 必须把工具调用审计为 SUCCEEDED");
        assertNull(toolCall.get("error_code"));
        assertNotNull(toolCall.get("arguments_digest"), "executor 只落参数摘要");
        assertEquals(64, String.valueOf(toolCall.get("arguments_digest")).length());
        assertNotNull(toolCall.get("finished_at"), "真实 executor 必须完成审计终态");
        long toolCallId = ((Number) toolCall.get("id")).longValue();

        List<AgentRunEvent> events = eventMapper.selectAfter(runId, 0);
        List<String> eventTypes = events.stream().map(AgentRunEvent::getEventType).toList();
        assertEquals("run.started", eventTypes.get(0), "真实 run loop 发起事件: " + eventTypes);
        assertTrue(eventTypes.containsAll(List.of(
                        "run.started", "tool.started", "tool.completed", "action.proposed", "run.waiting_confirmation")),
                "真实 executor/loop 事件缺失: " + eventTypes);
        assertEquals("run.waiting_confirmation", eventTypes.get(eventTypes.size() - 1),
                "等待确认必须是生成阶段的最后一个事件: " + eventTypes);
        assertEquals(eventTypes.size(), new HashSet<>(eventTypes).size(), "同一 run 事件不应重复: " + eventTypes);
        for (int i = 0; i < events.size(); i++) {
            assertEquals(i + 1, events.get(i).getSeq(), "事件 seq 必须从 1 连续递增");
        }
        JsonNode proposedPayload = null;
        JsonNode waitingPayload = null;
        JsonNode toolCompletedPayload = null;
        for (AgentRunEvent event : events) {
            JsonNode payload = objectMapper.readTree(event.getPayloadJson());
            switch (event.getEventType()) {
                case "action.proposed" -> proposedPayload = payload;
                case "run.waiting_confirmation" -> waitingPayload = payload;
                case "tool.completed" -> toolCompletedPayload = payload;
                default -> { }
            }
        }
        assertNotNull(proposedPayload, "必须有 action.proposed 事件");
        assertNotNull(waitingPayload, "必须有 run.waiting_confirmation 事件");
        assertNotNull(toolCompletedPayload, "必须有 tool.completed 事件");
        assertEquals(actionId, proposedPayload.path("actionId").asLong());
        assertEquals("PROPOSED", proposedPayload.path("status").asText());
        assertEquals("EXECUTABLE", proposedPayload.path("mode").asText());
        assertEquals("BILL_MARK_PAID", proposedPayload.path("kind").asText());
        assertEquals(toolCallId, toolCompletedPayload.path("toolCallId").asLong());
        assertEquals(TOOL_NAME, toolCompletedPayload.path("toolName").asText());
        assertEquals("SUCCEEDED", toolCompletedPayload.path("status").asText());
        assertEquals(actionId, waitingPayload.path("actionId").asLong());
        assertEquals("WAITING_CONFIRMATION", waitingPayload.path("status").asText());

        AgentAction proposed = actionMapper.selectById(actionId);
        assertNotNull(proposed, "真实 AgentActionCreator 必须落 agent_action");
        assertEquals(runId, proposed.getRunId());
        assertEquals(conversationId, proposed.getConversationId());
        assertEquals(TEACHER, proposed.getTeacherId());
        assertEquals("admin", proposed.getArea());
        assertEquals("EXECUTABLE", proposed.getMode());
        assertEquals("BILL_MARK_PAID", proposed.getKind());
        assertEquals("PROPOSED", proposed.getStatus());
        assertEquals("BILL", proposed.getTargetType());
        assertEquals(billId, proposed.getTargetId());
        assertEquals(actionId, proposedPayload.path("actionId").asLong());
        assertNotNull(proposed.getRevision(), "revision 必须由服务端生成");
        assertEquals(64, proposed.getRevision().length());
        assertEquals(proposed.getRevision(), proposedPayload.path("revision").asText());
        assertNotNull(proposed.getImpactDigest(), "impact_digest 必须由服务端生成");
        assertEquals(64, proposed.getImpactDigest().length());
        assertEquals(proposed.getImpactDigest(), proposedPayload.path("impactDigest").asText());
        assertNotNull(proposed.getTraceId(), "动作必须生成固定 trace_id");
        assertFalse(proposed.getTraceId().isBlank());
        assertNotNull(proposed.getPreviewJson(), "preview_json 必须由真实 preview 生成");
        assertNotNull(proposed.getExpiresAt(), "EXECUTABLE 动作必须有有效期");
        assertTrue(proposed.getExpiresAt().isAfter(proposed.getCreatedAt()), "expires_at 应晚于创建时间");

        JsonNode payloadJson = objectMapper.readTree(proposed.getPayloadJson());
        assertEquals(billId, payloadJson.path("billId").asLong());
        assertEquals(paidDate, payloadJson.path("paidDate").asText());
        assertFalse(payloadJson.has("amount"), "payload 只保留规范化业务字段，金额不得来自模型");

        JsonNode previewJson = objectMapper.readTree(proposed.getPreviewJson());
        assertEquals(billId, previewJson.path("bill").path("billId").asLong());
        assertEquals("UNPAID", previewJson.path("bill").path("beforeStatus").asText());
        assertEquals("PAID", previewJson.path("bill").path("afterStatus").asText());
        assertEquals(BILL_TOTAL, previewJson.path("bill").path("totalAmount").asInt());
        assertEquals(paidDate, previewJson.path("bill").path("paidDate").asText());
        assertTrue(previewJson.path("bill").path("items").isArray());
        assertTrue(previewJson.path("impacts").size() > 0, "preview.impacts 必须非空");
        assertTrue(previewJson.path("title").asText().length() > 0, "preview.title 必须非空");

        // 确认前：业务未写、无操作日志、无 ACTION_RESULT（prepare 只读计算）。
        assertEquals("UNPAID", billMapper.selectById(billId).getStatus());
        assertNull(billMapper.selectById(billId).getPaidDate());
        assertEquals(0, opLogCount(), "确认前不得产生 operation_log");
        assertEquals(0, actionResultCount(actionId), "确认前不得产生 ACTION_RESULT");

        // ---------- 4. 真实 HTTP GET action 取得 actionId/expectedRevision，再真实 HTTP POST confirm ----------
        JsonNode actionView = jsonOf(mockMvc.perform(post("/api/agent/actions/{id}", actionId).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn());
        assertEquals("PROPOSED", actionView.path("data").path("status").asText());
        assertEquals("BILL_MARK_PAID", actionView.path("data").path("kind").asText());
        assertEquals(proposed.getRevision(), actionView.path("data").path("revision").asText());
        assertEquals(proposed.getImpactDigest(), actionView.path("data").path("impactDigest").asText());
        assertFalse(actionView.path("data").path("preview").isNull(), "HTTP 动作视图应包含真实 preview");
        String expectedRevision = actionView.path("data").path("revision").asText();
        assertFalse(expectedRevision.isBlank());

        // 确认请求体只含 expectedRevision，绝不携带业务参数/金额/日期。
        ObjectNode confirmBody = objectMapper.createObjectNode();
        confirmBody.put("expectedRevision", expectedRevision);
        MvcResult firstConfirmResult = mockMvc.perform(post("/api/agent/actions/{id}/confirm", actionId)
                        .header(HttpHeaders.AUTHORIZATION, bearer())
                        .header("X-Source-Client", SOURCE_CONFIRM_HEADER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmBody.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        JsonNode firstConfirm = jsonOf(firstConfirmResult);
        assertEquals(0, firstConfirm.path("code").asInt(), "confirm 应成功: " + firstConfirm);
        assertEquals("SUCCEEDED", firstConfirm.path("data").path("status").asText(), "确认响应动作终态: " + firstConfirm);
        assertEquals(actionId, firstConfirm.path("data").path("id").asLong());
        assertEquals("BILL_MARK_PAID", firstConfirm.path("data").path("kind").asText());
        assertEquals(proposed.getTraceId(), firstConfirm.path("data").path("traceId").asText());
        assertFalse(firstConfirm.path("data").path("result").isNull(), "确认响应应包含执行结果");
        assertFalse(firstConfirm.path("data").path("confirmedAt").isNull());
        assertFalse(firstConfirm.path("data").path("executedAt").isNull());

        // ---------- 5. 真实业务 Service 写入 + operation_log(trace/source) + 动作终态 + ACTION_RESULT ----------
        Bill paidBill = billMapper.selectById(billId);
        assertEquals("PAID", paidBill.getStatus(), "真实 BillService.markPaid 必须把收费单写为 PAID");
        assertEquals(paidDate, paidBill.getPaidDate().toString(), "收款日期由动作执行写入");
        assertEquals(BILL_TOTAL, paidBill.getTotalAmount(), "金额不应被确认请求/模型改动");
        assertEquals(TEACHER, paidBill.getTeacherId());
        assertEquals(1, count("SELECT COUNT(*) FROM css_bill WHERE teacher_id = ?", TEACHER), "收费单不得重复插入");

        AgentAction succeeded = actionMapper.selectById(actionId);
        assertEquals("SUCCEEDED", succeeded.getStatus(), "动作应进入终态 SUCCEEDED");
        assertNotNull(succeeded.getConfirmedAt(), "confirmed_at 必须写入");
        assertNotNull(succeeded.getExecutedAt(), "executed_at 必须写入");
        assertNull(succeeded.getErrorCode());
        assertNull(succeeded.getErrorMessage());
        assertEquals(proposed.getTraceId(), succeeded.getTraceId(), "执行不得更换动作 trace_id");
        assertNotNull(succeeded.getResultJson(), "result_json 必须由真实执行结果生成");
        JsonNode resultJson = objectMapper.readTree(succeeded.getResultJson());
        assertEquals("已将收费单 #" + billId + " 标记为已收", resultJson.path("summary").asText());
        assertEquals("BILL", resultJson.path("objects").get(0).path("type").asText());
        assertEquals(billId, resultJson.path("objects").get(0).path("id").asLong());
        assertEquals(resultJson, firstConfirm.path("data").path("result"), "HTTP 响应 result 应与落库 result_json 一致");
        assertEquals("已将收费单 #" + billId + " 标记为已收",
                firstConfirm.path("data").path("result").path("summary").asText());

        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
                "SELECT id, teacher_id, student_id, object_type, object_id, action, from_status, to_status, "
                        + "source_client, trace_id, actor_id FROM css_operation_log WHERE teacher_id = ? ORDER BY id",
                TEACHER);
        assertEquals(1, logs.size(), "确认一次只应产生一条 operation_log，实际: " + logs);
        Map<String, Object> log = logs.get(0);
        assertEquals("BILL", log.get("object_type"));
        assertEquals(billId, ((Number) log.get("object_id")).longValue());
        assertEquals(studentId, ((Number) log.get("student_id")).longValue());
        assertEquals("BILL_MARK_PAID", log.get("action"));
        assertEquals("UNPAID", log.get("from_status"));
        assertEquals("PAID", log.get("to_status"));
        assertEquals(TEACHER, ((Number) log.get("actor_id")).longValue());
        assertEquals(SOURCE_ADMIN, log.get("source_client"),
                "source_client 必须由动作 area=admin 推导，不能取确认请求头 web-workbench");
        assertNotNull(log.get("trace_id"), "operation_log.trace_id 必须非空");
        assertEquals(succeeded.getTraceId(), log.get("trace_id"), "operation_log.trace_id 必须等于 agent_action.trace_id");
        long logId = ((Number) log.get("id")).longValue();

        List<Map<String, Object>> resultMessages = jdbcTemplate.queryForList(
                "SELECT id, run_id, conversation_id, teacher_id, action_id, content, meta_json FROM css_agent_message "
                        + "WHERE role = 'ACTION_RESULT' AND action_id = ?", actionId);
        assertEquals(1, resultMessages.size(), "确认成功后必须新增且仅一条 ACTION_RESULT 消息");
        Map<String, Object> resultMessage = resultMessages.get(0);
        long resultMessageId = ((Number) resultMessage.get("id")).longValue();
        assertEquals(runId, ((Number) resultMessage.get("run_id")).longValue());
        assertEquals(conversationId, ((Number) resultMessage.get("conversation_id")).longValue());
        assertEquals(TEACHER, ((Number) resultMessage.get("teacher_id")).longValue());
        assertTrue(String.valueOf(resultMessage.get("content")).contains("已将收费单 #" + billId));
        JsonNode metaJson = objectMapper.readTree(String.valueOf(resultMessage.get("meta_json")));
        assertEquals(actionId, metaJson.path("actionId").asLong());
        assertEquals("SUCCEEDED", metaJson.path("status").asText());

        // 动作确认不回写 run 状态（详设 §9.1：run 是生成阶段静止态，WAITING_CONFIRMATION 保持）。
        JsonNode afterConfirmDetail = jsonOf(mockMvc.perform(post("/api/agent/runs/{id}", runId).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk()).andReturn());
        assertEquals("WAITING_CONFIRMATION", afterConfirmDetail.path("data").path("run").path("status").asText(),
                "动作确认不应改写 run 状态");

        LocalDateTime confirmedBeforeSecond = succeeded.getConfirmedAt();
        LocalDateTime executedBeforeSecond = succeeded.getExecutedAt();

        // ---------- 6. 同一 actionId/expectedRevision 再次 HTTP confirm：幂等，不重复写 ----------
        MvcResult secondConfirmResult = mockMvc.perform(post("/api/agent/actions/{id}/confirm", actionId)
                        .header(HttpHeaders.AUTHORIZATION, bearer())
                        .header("X-Source-Client", SOURCE_CONFIRM_HEADER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmBody.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        JsonNode secondConfirm = jsonOf(secondConfirmResult);
        assertEquals(0, secondConfirm.path("code").asInt(), "重复确认应仍成功: " + secondConfirm);
        assertEquals("SUCCEEDED", secondConfirm.path("data").path("status").asText());
        assertEquals(actionId, secondConfirm.path("data").path("id").asLong());
        assertEquals(firstConfirm.path("data").path("result"), secondConfirm.path("data").path("result"),
                "重复确认应返回首次执行结果");
        assertEquals(confirmedBeforeSecond, actionMapper.selectById(actionId).getConfirmedAt(),
                "重复确认不得刷新 confirmed_at");
        assertEquals(executedBeforeSecond, actionMapper.selectById(actionId).getExecutedAt(),
                "重复确认不得刷新 executed_at");

        assertEquals(1, count("SELECT COUNT(*) FROM css_bill WHERE teacher_id = ?", TEACHER), "重复确认不得新增收费单");
        Bill billAfterSecond = billMapper.selectById(billId);
        assertEquals("PAID", billAfterSecond.getStatus());
        assertEquals(paidDate, billAfterSecond.getPaidDate().toString());
        assertEquals(BILL_TOTAL, billAfterSecond.getTotalAmount());
        assertEquals(1, opLogCount(), "重复确认不得新增第二条 operation_log");
        List<Map<String, Object>> logsAfterSecond = jdbcTemplate.queryForList(
                "SELECT id, trace_id, source_client FROM css_operation_log WHERE teacher_id = ? ORDER BY id", TEACHER);
        assertEquals(1, logsAfterSecond.size());
        assertEquals(logId, ((Number) logsAfterSecond.get(0).get("id")).longValue(), "原 operation_log 行应保持不变");
        assertEquals(succeeded.getTraceId(), logsAfterSecond.get(0).get("trace_id"));
        assertEquals(SOURCE_ADMIN, logsAfterSecond.get(0).get("source_client"));
        assertEquals(1, actionResultCount(actionId), "重复确认不得新增第二条 ACTION_RESULT");
        List<Map<String, Object>> resultMessagesAfterSecond = jdbcTemplate.queryForList(
                "SELECT id FROM css_agent_message WHERE role = 'ACTION_RESULT' AND action_id = ?", actionId);
        assertEquals(1, resultMessagesAfterSecond.size());
        assertEquals(resultMessageId, ((Number) resultMessagesAfterSecond.get(0).get("id")).longValue(),
                "原 ACTION_RESULT 行应保持不变");
        assertEquals(1, count("SELECT COUNT(*) FROM css_student WHERE name = ?", STUDENT_NAME),
                "重复确认不得新增学生/业务行");
        AgentAction afterSecond = actionMapper.selectById(actionId);
        assertEquals("SUCCEEDED", afterSecond.getStatus(), "重复确认后动作仍为终态");
        assertEquals(1, count("SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", runId),
                "一次真实 run 只产生一个动作，确认/重复确认不新增动作");

        // 确认与重复确认都不消耗模型调用：整个链路模型只被真实 loop 调用 1 次。
        verify(modelClient, times(1)).complete(any());
    }

    // ------------------------------------------------------------------ helpers

    private JsonNode awaitWaitingConfirmation(long runId, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        String last = null;
        while (System.currentTimeMillis() < deadline) {
            MvcResult result = mockMvc.perform(post("/api/agent/runs/{id}", runId).header("X-Source-Client", "web-admin")
                            .header(HttpHeaders.AUTHORIZATION, bearer()))
                    .andExpect(status().isOk()).andReturn();
            last = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
            JsonNode root = objectMapper.readTree(last);
            assertEquals(0, root.path("code").asInt(), "GET run 失败: " + last);
            String status = root.path("data").path("run").path("status").asText();
            if ("WAITING_CONFIRMATION".equals(status)) {
                return root;
            }
            if (!"RUNNING".equals(status)) {
                throw new AssertionError("真实 run 未停在 WAITING_CONFIRMATION，当前 status=" + status + "，响应: " + last);
            }
            Thread.sleep(25);
        }
        throw new AssertionError("真实 run 在 " + timeoutMs + "ms 内未进入 WAITING_CONFIRMATION，最后响应: " + last);
    }

    private int opLogCount() {
        return count("SELECT COUNT(*) FROM css_operation_log WHERE teacher_id = ? AND object_type = 'BILL' AND object_id = ?",
                TEACHER, billId);
    }

    private int actionResultCount(long actionId) {
        return count("SELECT COUNT(*) FROM css_agent_message WHERE role = 'ACTION_RESULT' AND action_id = ?", actionId);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    private JsonNode jsonOf(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String bearer() {
        return "Bearer " + jwtTokenProvider.generate(TEACHER, PHONE);
    }
}
