package com.css.agent.runtime;

import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.model.AgentModelClient;
import com.css.agent.model.AgentModelErrorKind;
import com.css.agent.model.AgentModelException;
import com.css.agent.model.AgentModelRequest;
import com.css.agent.model.AgentModelResponse;
import com.css.agent.model.AgentModelToolCall;
import com.css.agent.model.AgentModelUsage;
import com.css.agent.support.AgentTestDataCleaner;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolRegistry;
import com.css.agent.tool.ToolType;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * 工具路由运行时集成测试（design-detail §7.2，非 full 模式）：
 * 使用隔离库 course_scheduling_test_w2 + 脚本化假模型；真实 AgentRunLoop/Worker/Executor，
 * 覆盖纯查询不下发写工具、未下发工具守卫、二阶段文本/只读结果补发、补发上限与步数/配额/取消约束、
 * writeLocked 解释调用路由记录、模型异常早退路由补写。
 */
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/course_scheduling_test_w2?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true",
        "app.agent.enabled=true",
        "app.agent.base-url=https://api.example.com/v1",
        "app.agent.api-key=sk-w2-routing-test-fake",
        "app.agent.model=fake-model",
        "app.agent.allowed-base-urls=https://api.example.com/v1",
        "app.agent.retry-backoff-ms=0",
        "app.agent.heartbeat-ms=60000"
})
class AgentToolRoutingApiTest extends AbstractApiTest {

    private static final long TEACHER = 971001L;
    private static final String PHONE = "13800097101";
    private static final long FIXTURE_SUBJECT_ID = 971300L;
    private static final long FIXTURE_STUDENT_ID = 971101L;
    private static final long FIXTURE_COURSE_ID = 971301L;
    private static final long FIXTURE_LESSON_ID = 971501L;

    @MockBean
    private AgentModelClient modelClient;

    @Autowired
    private AgentTestDataCleaner cleaner;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private AgentConversationMapper conversationMapper;
    @Autowired
    private AgentMessageMapper messageMapper;
    @Autowired
    private AgentRunMapper runMapper;
    @Autowired
    private AgentRunWorker runWorker;
    @Autowired
    private AgentRunCapacityLimiter capacityLimiter;
    @Autowired
    private AgentToolRegistry toolRegistry;
    @Autowired
    private AgentProperties agentProperties;

    @BeforeEach
    void setUp() {
        resetModelClient();
        jdbcTemplate.update("INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city) VALUES (?, ?, 'x', 'W2路由测试教师', '')",
                TEACHER, PHONE);
        cleaner.cleanByTeacher(TEACHER);
        cleanFixtures();
    }

    @AfterEach
    void tearDown() {
        cleaner.cleanByTeacher(TEACHER);
        cleanFixtures();
    }

    @Test
    void pureQueryRequestOffersNoPrepareOrGuideToolsToModel() throws Exception {
        List<AgentModelRequest> requests = scriptResponses(text("本月课次查询结果如下。"));
        AgentRun run = createRun("帮我查一下本月课次情况，只查看不改动");

        assertTrue(capacityLimiter.tryReserve());
        runWorker.run(run.getId());

        AgentRun finished = runMapper.selectById(run.getId());
        assertEquals("COMPLETED", finished.getStatus());
        assertNotNull(finished.getFinalMessageId());
        assertEquals(0, count("SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", run.getId()));

        assertEquals(1, requests.size());
        AgentModelRequest request = requests.get(0);
        assertEquals("auto", request.toolChoice());
        assertFalse(request.tools().isEmpty());
        List<String> toolNames = request.tools().stream().map(tool -> tool.name()).toList();
        for (String base : List.of("student_search", "lesson_list", "bill_list")) {
            assertTrue(toolNames.contains(base), "基础只读集必须下发: " + base);
        }
        for (String name : toolNames) {
            AgentTool tool = toolRegistry.find(name).orElseThrow();
            assertEquals(ToolType.READ_ONLY, tool.type(), "纯查询不得下发写/引导工具: " + name);
        }

        List<String> eventTypes = jdbcTemplate.queryForList(
                "SELECT event_type FROM css_agent_run_event WHERE run_id = ? ORDER BY seq", String.class, run.getId());
        assertEquals(List.of("run.started", "message.completed", "run.completed"), eventTypes);

        String routeJson = finished.getToolRouteJson();
        assertNotNull(routeJson, "成功模型调用应与 stepCount 一并写入 tool_route_json");
        assertFalse(routeJson.contains("只查看不改动"), "路由日志不得包含用户消息原文");
        JsonNode route = objectMapper.readTree(routeJson);
        assertEquals(1, route.path("version").asInt());
        assertFalse(route.path("truncated").asBoolean());
        assertEquals(1, route.path("calls").size());
        JsonNode first = route.path("calls").get(0);
        assertEquals(1, first.path("step").asInt());
        assertEquals("INITIAL", first.path("stage").asText());
        assertEquals("selective", first.path("mode").asText());
        assertEquals(toolNames, texts(first.path("toolNames")));
        assertFalse(first.path("reason").asText().isBlank());
    }

    @Test
    void forgedUndeliveredToolCallIsRejectedWithToolNotAllowed() throws Exception {
        List<AgentModelRequest> requests = new ArrayList<>();
        List<AgentModelResponse> responses = List.of(
                new AgentModelResponse(null, List.of(new AgentModelToolCall("call_forged_1",
                        "prepare_student_update", "{}")), "tool_calls", AgentModelUsage.of(10, 5, 15)),
                text("抱歉，不能办理该操作。"));
        int[] index = {0};
        when(modelClient.complete(any())).thenAnswer(invocation -> {
            requests.add(invocation.getArgument(0));
            return responses.get(Math.min(index[0]++, responses.size() - 1));
        });
        AgentRun run = createRun("帮我查一下本月课次情况，只查看不改动");

        assertTrue(capacityLimiter.tryReserve());
        runWorker.run(run.getId());

        AgentRun finished = runMapper.selectById(run.getId());
        assertNotEquals("WAITING_CONFIRMATION", finished.getStatus());
        assertEquals("COMPLETED", finished.getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", run.getId()));
        assertEquals(0, count("SELECT COUNT(*) FROM css_agent_tool_call WHERE run_id = ?", run.getId()),
                "未下发工具必须在建审计行前被守卫拒绝");

        assertEquals(2, requests.size());
        AgentModelRequest firstRequest = requests.get(0);
        assertFalse(firstRequest.tools().stream().map(tool -> tool.name()).toList().contains("prepare_student_update"));
        AgentModelRequest secondRequest = requests.get(1);
        assertEquals("none", secondRequest.toolChoice());
        assertTrue(secondRequest.tools().isEmpty(), "writeLocked 后解释调用不得携带工具");
        String toolContent = secondRequest.messages().stream()
                .filter(m -> "tool".equals(m.role()) && "call_forged_1".equals(m.toolCallId()))
                .map(m -> m.content())
                .findFirst().orElseThrow();
        JsonNode payload = objectMapper.readTree(toolContent);
        assertFalse(payload.path("ok").asBoolean());
        assertEquals("TOOL_NOT_ALLOWED", payload.path("error").path("code").asText());
        assertTrue(payload.path("data").isNull());
    }

    @Test
    void crossDomainQuestionTriggersExpansionAndCompletes() throws Exception {
        seedLessonFixture();
        List<AgentModelRequest> requests = new ArrayList<>();
        List<AgentModelResponse> responses = List.of(
                new AgentModelResponse(null, List.of(new AgentModelToolCall("call_read_lesson",
                        "lesson_get", "{\"lessonId\":" + FIXTURE_LESSON_ID + "}")), "tool_calls",
                        AgentModelUsage.of(20, 10, 30)),
                text("该学生本月课次情况已查询完成。"));
        int[] index = {0};
        when(modelClient.complete(any())).thenAnswer(invocation -> {
            requests.add(invocation.getArgument(0));
            return responses.get(Math.min(index[0]++, responses.size() - 1));
        });
        AgentRun run = createRun("查一下这个学生的课次情况");

        assertTrue(capacityLimiter.tryReserve());
        runWorker.run(run.getId());

        AgentRun finished = runMapper.selectById(run.getId());
        assertEquals("COMPLETED", finished.getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", run.getId()));
        assertEquals(2, requests.size(), "只读结果命中未覆盖业务域后应补发一次再回答");

        List<String> firstTools = requests.get(0).tools().stream().map(tool -> tool.name()).toList();
        List<String> secondTools = requests.get(1).tools().stream().map(tool -> tool.name()).toList();
        assertFalse(firstTools.contains("finance_summary"));
        assertFalse(firstTools.contains("bill_get"));
        assertTrue(secondTools.contains("finance_summary"), "补发后应下发 FINANCE 只读工具");
        assertTrue(secondTools.contains("bill_get"));
        assertTrue(secondTools.containsAll(firstTools), "补发只增不减");
        for (String name : secondTools) {
            AgentTool tool = toolRegistry.find(name).orElseThrow();
            assertEquals(ToolType.READ_ONLY, tool.type(), "纯查询补发不得下发写工具: " + name);
        }

        JsonNode route = objectMapper.readTree(finished.getToolRouteJson());
        assertEquals(2, route.path("calls").size());
        JsonNode initial = route.path("calls").get(0);
        JsonNode expanded = route.path("calls").get(1);
        assertEquals(1, initial.path("step").asInt());
        assertEquals("INITIAL", initial.path("stage").asText());
        assertEquals(firstTools, texts(initial.path("toolNames")));
        assertEquals(2, expanded.path("step").asInt());
        assertEquals("EXPANSION_1", expanded.path("stage").asText());
        assertEquals(secondTools, texts(expanded.path("toolNames")));
        assertTrue(expanded.path("reason").asText().startsWith("EXPANSION_READ_KEYS:"));
    }

    @Test
    void textDenialTriggersExpansionAndAvoidsUnsupportedReply() throws Exception {
        List<AgentModelRequest> requests = new ArrayList<>();
        List<AgentModelResponse> responses = List.of(
                text("抱歉，无法查询收费单信息。"),
                text("收费单查询结果：本月未收 0 元。"));
        int[] index = {0};
        when(modelClient.complete(any())).thenAnswer(invocation -> {
            requests.add(invocation.getArgument(0));
            return responses.get(Math.min(index[0]++, responses.size() - 1));
        });
        AgentRun run = createRun("查看这个学生的基本信息");

        assertTrue(capacityLimiter.tryReserve());
        runWorker.run(run.getId());

        AgentRun finished = runMapper.selectById(run.getId());
        assertEquals("COMPLETED", finished.getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", run.getId()));
        AgentMessage finalMessage = messageMapper.selectById(finished.getFinalMessageId());
        assertNotNull(finalMessage);
        assertEquals("收费单查询结果：本月未收 0 元。", finalMessage.getContent());
        assertFalse(finalMessage.getContent().contains("无法查询"));

        assertEquals(2, requests.size());
        List<String> firstTools = requests.get(0).tools().stream().map(tool -> tool.name()).toList();
        List<String> secondTools = requests.get(1).tools().stream().map(tool -> tool.name()).toList();
        assertFalse(firstTools.contains("finance_summary"));
        assertTrue(secondTools.contains("finance_summary"));
        assertTrue(requests.get(1).messages().stream()
                        .anyMatch(m -> "assistant".equals(m.role())
                                && "抱歉，无法查询收费单信息。".equals(m.content())
                                && (m.toolCalls() == null || m.toolCalls().isEmpty())),
                "拒答文本应作为无工具调用的 assistant 消息回送模型");

        JsonNode route = objectMapper.readTree(finished.getToolRouteJson());
        assertEquals(2, route.path("calls").size());
        assertEquals("INITIAL", route.path("calls").get(0).path("stage").asText());
        JsonNode expansion = route.path("calls").get(1);
        assertEquals("EXPANSION_1", expansion.path("stage").asText());
        assertEquals("EXPANSION_TEXT:FINANCE", expansion.path("reason").asText());
        assertEquals(secondTools, texts(expansion.path("toolNames")));
    }

    @Test
    void expansionStopsAtMaxAndPreservesStepTimeoutQuotaLimits() throws Exception {
        int originalMaxExpansions = agentProperties.getToolRouteMaxExpansions();
        int originalMaxSteps = agentProperties.getMaxSteps();
        int originalTokenQuota = agentProperties.getDailyTokenQuota();
        try {
            // ---------- A. 补发次数上限（max-expansions=1）：第二次拒答不再补发 ----------
            agentProperties.setToolRouteMaxExpansions(1);
            resetModelClient();
            List<AgentModelRequest> requestsA = scriptResponses(
                    text("抱歉，无法查询收费单。"),
                    text("抱歉，无法查看课表。"));
            AgentRun runA = createRun("查看这个学生的档案信息");
            assertTrue(capacityLimiter.tryReserve());
            runWorker.run(runA.getId());

            AgentRun finishedA = runMapper.selectById(runA.getId());
            assertEquals("COMPLETED", finishedA.getStatus());
            assertEquals(0, count("SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", runA.getId()));
            assertEquals(2, requestsA.size(), "达到补发上限后不再发起第二次补发");
            List<String> toolsA1 = requestsA.get(0).tools().stream().map(tool -> tool.name()).toList();
            List<String> toolsA2 = requestsA.get(1).tools().stream().map(tool -> tool.name()).toList();
            assertFalse(toolsA1.contains("finance_summary"));
            assertTrue(toolsA2.contains("finance_summary"));
            assertFalse(toolsA2.contains("schedule_grid"), "达到上限不得再补 TEACHING 工具");
            JsonNode routeA = objectMapper.readTree(finishedA.getToolRouteJson());
            assertEquals(2, routeA.path("calls").size());
            assertEquals("INITIAL", routeA.path("calls").get(0).path("stage").asText());
            assertEquals("EXPANSION_1", routeA.path("calls").get(1).path("stage").asText());

            // ---------- B. 步数上限：补发后下一步超过 maxSteps 时不再补发 ----------
            agentProperties.setToolRouteMaxExpansions(originalMaxExpansions);
            agentProperties.setMaxSteps(1);
            cleaner.cleanByTeacher(TEACHER);
            resetModelClient();
            List<AgentModelRequest> requestsB = scriptResponses(text("抱歉，无法查询收费单。"));
            AgentRun runB = createRun("查看这个学生的档案信息");
            assertTrue(capacityLimiter.tryReserve());
            runWorker.run(runB.getId());

            AgentRun finishedB = runMapper.selectById(runB.getId());
            assertEquals("COMPLETED", finishedB.getStatus());
            assertEquals(1, requestsB.size(), "下一步超过 maxSteps 不得补发");
            assertEquals(0, count("SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", runB.getId()));
            List<String> toolsB = requestsB.get(0).tools().stream().map(tool -> tool.name()).toList();
            assertFalse(toolsB.contains("finance_summary"));
            JsonNode routeB = objectMapper.readTree(finishedB.getToolRouteJson());
            assertEquals(1, routeB.path("calls").size());
            assertEquals("INITIAL", routeB.path("calls").get(0).path("stage").asText());

            // ---------- C. 配额约束：补发步骤仍走 reserveModelCall，耗尽后 AGENT_QUOTA_EXCEEDED ----------
            agentProperties.setMaxSteps(originalMaxSteps);
            agentProperties.setDailyTokenQuota(originalTokenQuota);
            cleaner.cleanByTeacher(TEACHER);
            resetModelClient();
            List<AgentModelRequest> requestsC = new ArrayList<>();
            when(modelClient.complete(any())).thenAnswer(invocation -> {
                requestsC.add(invocation.getArgument(0));
                // 首轮预留已通过；在模型返回后把日额度降到 1，使补发轮次预留必然失败。
                agentProperties.setDailyTokenQuota(1);
                return text("抱歉，无法查询收费单。");
            });
            AgentRun runC = createRun("查看这个学生的档案信息");
            assertTrue(capacityLimiter.tryReserve());
            runWorker.run(runC.getId());

            AgentRun finishedC = runMapper.selectById(runC.getId());
            assertEquals("FAILED", finishedC.getStatus());
            assertEquals("AGENT_QUOTA_EXCEEDED", finishedC.getErrorCode());
            assertEquals(1, requestsC.size(), "配额不足不得发起补发模型调用");
            assertEquals(0, count("SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", runC.getId()));
            JsonNode routeC = objectMapper.readTree(finishedC.getToolRouteJson());
            assertEquals(2, routeC.path("calls").size(), "补发早退路径仍应补写已尝试路由");
            assertEquals("EXPANSION_1", routeC.path("calls").get(1).path("stage").asText());
            assertTrue(routeC.path("calls").get(1).path("toolNames").toString().contains("finance_summary"));

            // ---------- D. 取消约束：响应回调内置取消，下一轮循环头直接安全点取消且不再补发 ----------
            agentProperties.setToolRouteMaxExpansions(originalMaxExpansions);
            agentProperties.setMaxSteps(originalMaxSteps);
            agentProperties.setDailyTokenQuota(originalTokenQuota);
            cleaner.cleanByTeacher(TEACHER);
            resetModelClient();
            List<AgentModelRequest> requestsD = new ArrayList<>();
            AgentRun runD = createRun("查看这个学生的档案信息");
            when(modelClient.complete(any())).thenAnswer(invocation -> {
                requestsD.add(invocation.getArgument(0));
                // 首轮拒答文本本可触发 FINANCE 补发；在模型返回前标记取消，模拟“模型调用期间用户取消”。
                jdbcTemplate.update("UPDATE css_agent_run SET cancel_requested = 1 WHERE id = ?", runD.getId());
                return text("抱歉，无法查询收费单。");
            });
            assertTrue(capacityLimiter.tryReserve());
            runWorker.run(runD.getId());

            AgentRun finishedD = runMapper.selectById(runD.getId());
            assertEquals("CANCELLED", finishedD.getStatus(), "已请求取消时不得再发起补发，应走安全点取消");
            assertNull(finishedD.getFinalMessageId(), "取消终态不写最终助手消息");
            assertNull(finishedD.getErrorCode(), "取消不是失败，不得写入错误码");
            assertEquals(1, requestsD.size(), "取消后不得发生第二次补发模型调用");
            assertEquals(0, count("SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", runD.getId()));
            List<String> toolsD = requestsD.get(0).tools().stream().map(tool -> tool.name()).toList();
            assertFalse(toolsD.contains("finance_summary"), "首轮 INITIAL 路由尚未下发 FINANCE 工具");
            JsonNode routeD = objectMapper.readTree(finishedD.getToolRouteJson());
            assertNotNull(routeD, "取消前已完成的首轮路由仍应保留在 tool_route_json");
            assertEquals(1, routeD.path("calls").size(), "取消后不得追加 EXPANSION 路由条目");
            assertEquals("INITIAL", routeD.path("calls").get(0).path("stage").asText());
            assertEquals("selective", routeD.path("calls").get(0).path("mode").asText());
            assertFalse(routeD.toString().contains("EXPANSION_"), "取消后不得记录任何补发阶段");
            assertEquals(List.of("run.started", "run.cancelled"), jdbcTemplate.queryForList(
                    "SELECT event_type FROM css_agent_run_event WHERE run_id = ? ORDER BY seq", String.class, runD.getId()),
                    "取消路径只允许 run.started → run.cancelled，不产生 message.completed");
        } finally {
            agentProperties.setToolRouteMaxExpansions(originalMaxExpansions);
            agentProperties.setMaxSteps(originalMaxSteps);
            agentProperties.setDailyTokenQuota(originalTokenQuota);
        }
    }

    @Test
    void writeLockedExplainCallRecordsExplainOnlyRoute() throws Exception {
        List<AgentModelRequest> requests = new ArrayList<>();
        List<AgentModelResponse> responses = List.of(
                new AgentModelResponse(null, List.of(new AgentModelToolCall("call_bad_prepare",
                        "prepare_bill_mark_paid", "{}")), "tool_calls", AgentModelUsage.of(15, 5, 20)),
                text("请先确认收费单信息后再操作。"));
        int[] index = {0};
        when(modelClient.complete(any())).thenAnswer(invocation -> {
            requests.add(invocation.getArgument(0));
            return responses.get(Math.min(index[0]++, responses.size() - 1));
        });
        AgentRun run = createRun("请把这张收费单标记为已收");

        assertTrue(capacityLimiter.tryReserve());
        runWorker.run(run.getId());

        AgentRun finished = runMapper.selectById(run.getId());
        assertEquals("COMPLETED", finished.getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", run.getId()));
        assertEquals(2, requests.size());
        List<String> firstTools = requests.get(0).tools().stream().map(tool -> tool.name()).toList();
        assertTrue(firstTools.contains("prepare_bill_mark_paid"), "写意图命中应下发对应 PREPARE 工具");
        assertEquals("none", requests.get(1).toolChoice());
        assertTrue(requests.get(1).tools().isEmpty());

        JsonNode route = objectMapper.readTree(finished.getToolRouteJson());
        assertEquals(2, route.path("calls").size());
        JsonNode initial = route.path("calls").get(0);
        assertEquals("INITIAL", initial.path("stage").asText());
        assertEquals("selective", initial.path("mode").asText());
        JsonNode explain = route.path("calls").get(1);
        assertEquals(2, explain.path("step").asInt());
        assertEquals("EXPLAIN_ONLY", explain.path("stage").asText());
        assertEquals("selective", explain.path("mode").asText());
        assertEquals("WRITE_LOCKED", explain.path("reason").asText());
        assertEquals(0, explain.path("toolNames").size());
    }

    @Test
    void modelFailureRecordsAttemptedToolRoute() throws Exception {
        List<AgentModelRequest> requests = new ArrayList<>();
        when(modelClient.complete(any())).thenAnswer(invocation -> {
            requests.add(invocation.getArgument(0));
            throw new AgentModelException(AgentModelErrorKind.TIMEOUT);
        });
        AgentRun run = createRun("帮我查一下本月课次情况");

        assertTrue(capacityLimiter.tryReserve());
        runWorker.run(run.getId());

        AgentRun finished = runMapper.selectById(run.getId());
        assertEquals("FAILED", finished.getStatus());
        assertEquals("AGENT_MODEL_UNAVAILABLE", finished.getErrorCode());
        assertEquals(1, requests.size());
        assertEquals(0, count("SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", run.getId()));
        assertEquals(0, count("SELECT COUNT(*) FROM css_agent_tool_call WHERE run_id = ?", run.getId()));

        String routeJson = finished.getToolRouteJson();
        assertNotNull(routeJson, "模型异常早退路径也必须补写已尝试路由");
        JsonNode route = objectMapper.readTree(routeJson);
        assertEquals(1, route.path("calls").size());
        JsonNode first = route.path("calls").get(0);
        assertEquals(1, first.path("step").asInt());
        assertEquals("INITIAL", first.path("stage").asText());
        assertEquals("selective", first.path("mode").asText());
        assertEquals(requests.get(0).tools().stream().map(tool -> tool.name()).toList(),
                texts(first.path("toolNames")));
    }

    // ------------------------------------------------------------------ helpers

    private void resetModelClient() {
        reset(modelClient);
        doAnswer(invocation -> modelClient.complete(invocation.getArgument(0)))
                .when(modelClient).complete(any(), any());
    }

    private List<AgentModelRequest> scriptResponses(AgentModelResponse... responses) {
        List<AgentModelRequest> requests = new ArrayList<>();
        int[] index = {0};
        when(modelClient.complete(any())).thenAnswer(invocation -> {
            requests.add(invocation.getArgument(0));
            return responses[Math.min(index[0]++, responses.length - 1)];
        });
        return requests;
    }

    private static AgentModelResponse text(String content) {
        return new AgentModelResponse(content, List.of(), "stop", AgentModelUsage.of(10, 5, 15));
    }

    private AgentRun createRun(String message) {
        AgentConversation conversation = new AgentConversation();
        conversation.setTeacherId(TEACHER);
        conversation.setArea("admin");
        conversation.setTitle("W2 路由测试会话");
        conversation.setCreatedAt(LocalDateTime.now());
        conversation.setUpdatedAt(LocalDateTime.now());
        conversationMapper.insert(conversation);
        assertNotNull(conversation.getId());

        AgentRun run = new AgentRun();
        run.setConversationId(conversation.getId());
        run.setTeacherId(TEACHER);
        run.setArea("admin");
        run.setStatus("RUNNING");
        run.setClientRequestId("routing-" + UUID.randomUUID());
        run.setContextJson("{}");
        run.setModel("fake-model");
        // 版本默认已改为内容派生（空白默认），测试夹具直接写显式字面量
        run.setPromptVersion("teacher-agent-test");
        run.setToolSchemaVersion("teacher-tools-test");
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

        AgentMessage userMessage = new AgentMessage();
        userMessage.setConversationId(conversation.getId());
        userMessage.setRunId(run.getId());
        userMessage.setTeacherId(TEACHER);
        userMessage.setRole("USER");
        userMessage.setContent(message);
        userMessage.setCreatedAt(now);
        messageMapper.insert(userMessage);
        return run;
    }

    private void seedLessonFixture() {
        jdbcTemplate.update("INSERT INTO css_subject (id, name, enabled, sort_order) VALUES (?, 'W2路由测试学科', 1, 99)",
                FIXTURE_SUBJECT_ID);
        jdbcTemplate.update("INSERT INTO css_student (id, name, gender, grade_code, address, parent_name, parent_phone, school, remark, status) "
                        + "VALUES (?, 'W2路由测试学生', 'MALE', 'PRIMARY_3', '', '', '', '', '', 'ACTIVE')",
                FIXTURE_STUDENT_ID);
        jdbcTemplate.update("INSERT INTO css_course (id, teacher_id, student_id, subject_id, status, round) "
                        + "VALUES (?, ?, ?, ?, 'ACTIVE', 1)",
                FIXTURE_COURSE_ID, TEACHER, FIXTURE_STUDENT_ID, FIXTURE_SUBJECT_ID);
        jdbcTemplate.update("INSERT INTO css_lesson (id, teacher_id, student_id, course_id, lesson_date, slot_id, slot_name, "
                        + "slot_start, slot_end, planned_minutes, status, bill_id, paused_pending, belong_month) "
                        + "VALUES (?, ?, ?, ?, '2026-12-10', NULL, '上午', '08:00:00', '10:00:00', 120, 'PENDING', NULL, 0, '2026-12')",
                FIXTURE_LESSON_ID, TEACHER, FIXTURE_STUDENT_ID, FIXTURE_COURSE_ID);
    }

    private void cleanFixtures() {
        jdbcTemplate.update("DELETE FROM css_lesson_note WHERE lesson_id = ?", FIXTURE_LESSON_ID);
        jdbcTemplate.update("DELETE FROM css_lesson WHERE id = ?", FIXTURE_LESSON_ID);
        jdbcTemplate.update("DELETE FROM css_course WHERE id = ?", FIXTURE_COURSE_ID);
        jdbcTemplate.update("DELETE FROM css_student WHERE id = ?", FIXTURE_STUDENT_ID);
        jdbcTemplate.update("DELETE FROM css_subject WHERE id = ?", FIXTURE_SUBJECT_ID);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        if (array != null && array.isArray()) {
            for (JsonNode item : array) {
                values.add(item.asText());
            }
        }
        return values;
    }
}
