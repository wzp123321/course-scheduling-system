package com.css.agent.runtime;

import com.css.agent.config.AgentProperties;
import com.css.agent.context.AgentClarificationMetaCodec;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.model.AgentModelClient;
import com.css.agent.model.AgentModelMessage;
import com.css.agent.model.AgentModelRequest;
import com.css.agent.model.AgentModelResponse;
import com.css.agent.model.AgentModelToolCall;
import com.css.agent.model.AgentModelToolSpec;
import com.css.agent.model.AgentModelUsage;
import com.css.agent.policy.AgentArea;
import com.css.agent.runtime.AgentPromptBuilder;
import com.css.agent.support.AgentTestDataCleaner;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolRegistry;
import com.css.agent.tool.ClarifyCandidate;
import com.css.student.dto.PriceItemRequest;
import com.css.student.dto.StudentCreateRequest;
import com.css.student.service.StudentService;
import com.css.student.vo.StudentDetailVO;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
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
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * full 模式等价性与候选生命周期回归（tasks 2.3 / 3.2，design-detail §4.4 / §5 / §6 / §7.1 / §7.2）：
 * <ul>
 *   <li>full 模式与 v1 全量下发逐项等价（名称/描述/schema 参数一致），且拒答文本不触发二阶段补发；</li>
 *   <li>full 模式仍执行澄清候选生命周期：TTL 过期候选不注入模型提示，也不拦截合法 PREPARE 写工具。</li>
 * </ul>
 * 使用隔离库 course_scheduling_test_w2；模型客户端由 Mockito 脚本替代，绝不访问外部网络；工具执行器使用真实实现。
 */
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/course_scheduling_test_w2?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true",
        "app.agent.enabled=true",
        "app.agent.base-url=https://api.example.com/v1",
        "app.agent.api-key=sk-w2-full-mode-test-fake",
        "app.agent.model=fake-model",
        "app.agent.allowed-base-urls=https://api.example.com/v1",
        "app.agent.retry-backoff-ms=0",
        "app.agent.heartbeat-ms=60000",
        "app.agent.tool-routing-mode=full"
})
class AgentToolRoutingFullModeApiTest extends AbstractApiTest {

    private static final long TEACHER = 970011L;
    private static final String PHONE = "13800097011";
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    /** 上下文消息内的澄清候选段标签（上下文消息以 AgentPromptBuilder.CONTEXT_BEGIN 起始）。 */
    private static final String CANDIDATE_SECTION_MARKER = "<澄清候选>";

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
    private AgentToolRegistry toolRegistry;
    @Autowired
    private AgentRunWorker runWorker;
    @Autowired
    private AgentRunCapacityLimiter capacityLimiter;
    @Autowired
    private StudentService studentService;
    @Autowired
    private AgentProperties agentProperties;

    private Long subjectId;

    @BeforeEach
    void setUp() {
        reset(modelClient);
        // 接口 default 流式重载在 Mockito mock 上不会自动执行，模拟真实实现委托非流式 stub
        doAnswer(inv -> modelClient.complete(inv.getArgument(0)))
                .when(modelClient).complete(any(), any());
        jdbcTemplate.update("INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city) VALUES (?, ?, 'x', 'W2全量模式测试教师', '')",
                TEACHER, PHONE);
        cleaner.cleanByTeacher(TEACHER);
        subjectId = jdbcTemplate.queryForObject("SELECT id FROM css_subject WHERE enabled = 1 ORDER BY id LIMIT 1", Long.class);
        assertNotNull(subjectId, "测试库需存在已启用学科");
    }

    @AfterEach
    void tearDown() {
        cleaner.cleanByTeacher(TEACHER);
    }

    @Test
    void fullModeMatchesV1ToolSpecsAndNeverExpands() throws Exception {
        List<AgentModelRequest> captured = new ArrayList<>();
        when(modelClient.complete(any())).thenAnswer(invocation -> {
            AgentModelRequest request = invocation.getArgument(0);
            captured.add(request);
            // 首轮文本含拒答短语；用户消息含收费单词（selective 下会命中 FINANCE 分组）
            return new AgentModelResponse("无法查询收费单，没有相关工具。", List.of(), "stop",
                    AgentModelUsage.of(20, 10, 30));
        });

        AgentConversation conversation = insertConversation(TEACHER, "admin");
        AgentRun run = insertRun(conversation.getId(), TEACHER, "admin", "RUNNING");
        insertMessage(conversation.getId(), run.getId(), TEACHER, "USER",
                "帮我查一下本月收费单一共有多少，收费情况怎么样", null);

        runWorker(run.getId());

        AgentRun finished = runMapper.selectById(run.getId());
        assertEquals("COMPLETED", finished.getStatus(), "full 模式拒答文本应直接完成回答");
        assertEquals(1, captured.size(), "full 模式不得因拒答文本触发二阶段补发或第二次模型调用");
        AgentModelRequest request = captured.get(0);
        assertEquals("auto", request.toolChoice());

        List<AgentModelToolSpec> expected = expectedV1Specs(AgentArea.ADMIN);
        List<AgentModelToolSpec> actual = request.tools();
        assertEquals(expected.size(), actual.size(), "full 模式必须下发当前区域全部工具");
        assertTrue(expected.size() > 10, "admin 区域应为全量工具集");
        for (int i = 0; i < expected.size(); i++) {
            AgentModelToolSpec exp = expected.get(i);
            AgentModelToolSpec act = actual.get(i);
            assertEquals(exp.name(), act.name(), "工具顺序与名称必须与 forArea 一致");
            assertEquals(exp.description(), act.description(), "工具描述必须与 v1 一致: " + exp.name());
            assertEquals(exp.parameters(), act.parameters(), "工具 schema 参数必须与 v1 一致: " + exp.name());
            assertEquals(new ArrayList<>(exp.parameters().keySet()), new ArrayList<>(act.parameters().keySet()),
                    "schema 顶层参数顺序必须与 v1 一致: " + exp.name());
        }
        List<String> areaToolNames = toolNames(AgentArea.ADMIN);
        assertEquals(areaToolNames, actual.stream().map(AgentModelToolSpec::name).toList(),
                "full 模式下发的工具名清单必须等于 forArea(area) 名称序");

        String routeJson = jdbcTemplate.queryForObject(
                "SELECT tool_route_json FROM css_agent_run WHERE id = ?", String.class, run.getId());
        assertNotNull(routeJson, "full 模式成功步骤必须写入 tool_route_json");
        JsonNode route = objectMapper.readTree(routeJson);
        assertEquals(1, route.path("version").asInt());
        assertFalse(route.path("truncated").asBoolean());
        JsonNode calls = route.path("calls");
        assertEquals(1, calls.size(), "单次模型调用仅记录 1 条 FULL 路由");
        JsonNode call = calls.get(0);
        assertEquals(1, call.path("step").asInt());
        assertEquals("FULL", call.path("stage").asText());
        assertEquals("full", call.path("mode").asText());
        assertEquals("MODE_FULL", call.path("reason").asText());
        assertEquals(areaToolNames, textList(call.path("toolNames")),
                "FULL 路由的 toolNames 必须是全量区域工具名");
        assertFalse(routeJson.contains("EXPANSION_"), "full 模式不得出现任何补发阶段");
        assertEquals(0, countActions(run.getId()), "纯文本拒答不产生动作");
    }

    @Test
    void fullRoutingModeStillAppliesCandidateLifecycle() throws Exception {
        StudentDetailVO target = createStudent("全量模式生命周期目标生");
        List<ClarifyCandidate> candidates = List.of(
                new ClarifyCandidate("STUDENT", 880001L, "全量模式过期候选甲", "同名"));
        String expiredMeta = candidateMetaJson(LocalDateTime.now(SHANGHAI).minusDays(1), 1, "STUDENT", candidates);

        List<AgentModelRequest> captured = new ArrayList<>();
        when(modelClient.complete(any())).thenAnswer(invocation -> {
            AgentModelRequest request = invocation.getArgument(0);
            captured.add(request);
            if (captured.size() == 1) {
                return new AgentModelResponse(null,
                        List.of(new AgentModelToolCall("call_full_prepare_1", "prepare_student_update",
                                "{\"studentId\":" + target.id() + ",\"remark\":\"全量模式更新备注\"}")),
                        "tool_calls", AgentModelUsage.of(30, 15, 45));
            }
            return new AgentModelResponse("已生成待确认动作。", List.of(), "stop", AgentModelUsage.of(30, 10, 40));
        });

        AgentConversation conversation = insertConversation(TEACHER, "admin");
        AgentRun previous = insertRun(conversation.getId(), TEACHER, "admin", "COMPLETED");
        insertMessage(conversation.getId(), previous.getId(), TEACHER, "USER", "查一下叫同名生的学生", null);
        insertMessage(conversation.getId(), previous.getId(), TEACHER, "ASSISTANT",
                "存在同名学生，请确认是哪一位。", expiredMeta);

        AgentRun run = insertRun(conversation.getId(), TEACHER, "admin", "RUNNING");
        insertMessage(conversation.getId(), run.getId(), TEACHER, "USER",
                "把学生 " + target.name() + " 的档案备注改为 全量模式更新备注", null);

        runWorker(run.getId());

        AgentRun finished = runMapper.selectById(run.getId());
        assertEquals("WAITING_CONFIRMATION", finished.getStatus(),
                "过期候选不得拦截 full 模式的合法 PREPARE 写工具");
        assertEquals(1, captured.size(), "写准备成功后应立即进入确认态，不再追加模型调用");
        AgentModelRequest request = captured.get(0);
        assertEquals(toolNames(AgentArea.ADMIN), request.tools().stream().map(AgentModelToolSpec::name).toList(),
                "full 模式工具集始终为当前区域全量");
        assertTrue(request.tools().stream().anyMatch(t -> "prepare_student_update".equals(t.name())));
        assertNoCandidateInjected(request, "全量模式过期候选甲");

        Map<String, Object> action = jdbcTemplate.queryForMap(
                "SELECT kind, status, mode, target_id FROM css_agent_action WHERE run_id = ?", run.getId());
        assertEquals("STUDENT_UPDATE", action.get("kind"));
        assertEquals("PROPOSED", action.get("status"));
        assertEquals("EXECUTABLE", action.get("mode"));
        assertEquals(target.id().longValue(), ((Number) action.get("target_id")).longValue());
        assertEquals("原备注", studentService.detail(TEACHER, target.id()).remark(), "动作预览不得直接修改业务数据");

        String toolStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM css_agent_tool_call WHERE run_id = ? AND tool_name = ?",
                String.class, run.getId(), "prepare_student_update");
        assertEquals("SUCCEEDED", toolStatus, "真实执行器不得以 CANDIDATE_NOT_ALLOWED 拒绝该引用");
        String toolErrorCode = jdbcTemplate.queryForObject(
                "SELECT error_code FROM css_agent_tool_call WHERE run_id = ? AND tool_name = ?",
                String.class, run.getId(), "prepare_student_update");
        assertNull(toolErrorCode);

        String routeJson = jdbcTemplate.queryForObject(
                "SELECT tool_route_json FROM css_agent_run WHERE id = ?", String.class, run.getId());
        assertNotNull(routeJson);
        JsonNode calls = objectMapper.readTree(routeJson).path("calls");
        assertEquals(1, calls.size());
        assertEquals("FULL", calls.get(0).path("stage").asText());
        assertFalse(routeJson.contains("EXPANSION_"), "full 模式不得出现任何补发阶段");
    }

    // ------------------------------------------------------------------ helpers

    private List<AgentModelToolSpec> expectedV1Specs(AgentArea area) {
        List<AgentModelToolSpec> specs = new ArrayList<>();
        for (AgentTool tool : toolRegistry.forArea(area)) {
            specs.add(new AgentModelToolSpec(tool.name(), tool.description(), schemaOf(tool)));
        }
        return specs;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> schemaOf(AgentTool tool) {
        return tool.inputSchema() == null ? Map.of() : objectMapper.convertValue(tool.inputSchema(), Map.class);
    }

    private List<String> toolNames(AgentArea area) {
        return toolRegistry.forArea(area).stream().map(AgentTool::name).toList();
    }

    private List<String> textList(JsonNode array) {
        List<String> values = new ArrayList<>();
        if (array != null && array.isArray()) {
            for (JsonNode node : array) {
                values.add(node.asText());
            }
        }
        return values;
    }

    private void assertNoCandidateInjected(AgentModelRequest request, String candidateLabel) {
        AgentModelMessage system = request.messages().stream()
                .filter(message -> "system".equals(message.role()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("模型请求缺少 system 消息"));
        String systemContent = system.content() == null ? "" : system.content();
        assertFalse(systemContent.contains("<澄清候选>\n"), "澄清候选数据段不得拼入 system 提示");
        AgentModelMessage context = request.messages().stream()
                .filter(message -> "user".equals(message.role()) && message.content() != null
                        && message.content().startsWith(AgentPromptBuilder.CONTEXT_BEGIN))
                .findFirst()
                .orElseThrow(() -> new AssertionError("模型请求缺少服务端上下文消息"));
        int index = context.content().indexOf(CANDIDATE_SECTION_MARKER);
        assertTrue(index >= 0, "上下文消息应包含澄清候选段");
        String afterMarker = context.content().substring(index + CANDIDATE_SECTION_MARKER.length()).stripLeading();
        assertTrue(afterMarker.startsWith("[]"), "候选失效后送入模型的候选列表应为空，实际: "
                + afterMarker.substring(0, Math.min(60, afterMarker.length())));
        for (AgentModelMessage message : request.messages()) {
            String content = message.content() == null ? "" : message.content();
            assertFalse(content.contains(candidateLabel),
                    "候选失效后模型消息不得包含候选标签（role=" + message.role() + "）");
        }
    }

    private void runWorker(Long runId) {
        assertTrue(capacityLimiter.tryReserve());
        runWorker.run(runId);
    }

    private AgentConversation insertConversation(long teacherId, String area) {
        AgentConversation conversation = new AgentConversation();
        conversation.setTeacherId(teacherId);
        conversation.setArea(area);
        conversation.setTitle("W2 full 模式测试会话");
        conversation.setCreatedAt(LocalDateTime.now(SHANGHAI));
        conversation.setUpdatedAt(LocalDateTime.now(SHANGHAI));
        conversationMapper.insert(conversation);
        assertNotNull(conversation.getId());
        return conversation;
    }

    private AgentRun insertRun(Long conversationId, long teacherId, String area, String status) {
        AgentRun run = new AgentRun();
        run.setConversationId(conversationId);
        run.setTeacherId(teacherId);
        run.setArea(area);
        run.setStatus(status);
        run.setClientRequestId("full-" + UUID.randomUUID());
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
        LocalDateTime now = LocalDateTime.now(SHANGHAI);
        run.setStartedAt(now);
        run.setCreatedAt(now);
        run.setUpdatedAt(now);
        runMapper.insert(run);
        assertNotNull(run.getId());
        return run;
    }

    private AgentMessage insertMessage(Long conversationId, Long runId, long teacherId, String role,
                                       String content, String metaJson) {
        AgentMessage message = new AgentMessage();
        message.setConversationId(conversationId);
        message.setRunId(runId);
        message.setTeacherId(teacherId);
        message.setRole(role);
        message.setContent(content);
        message.setMetaJson(metaJson);
        message.setCreatedAt(LocalDateTime.now(SHANGHAI));
        messageMapper.insert(message);
        assertNotNull(message.getId());
        return message;
    }

    private StudentDetailVO createStudent(String name) {
        return studentService.create(TEACHER, new StudentCreateRequest(name, "FEMALE", "PRIMARY_4", "测试地址",
                "测试家长", "13900001111", "测试学校", "原备注",
                List.of(new PriceItemRequest(subjectId, 12000))));
    }

    private String candidateMetaJson(LocalDateTime createdAt, int turnIndex, String topicGroup,
                                     List<ClarifyCandidate> candidates) throws Exception {
        ObjectNode root = objectMapper.createObjectNode();
        ObjectNode clarification = root.putObject("clarification");
        clarification.put("sourceTool", "student_search");
        clarification.put("queryFingerprint", "student_search:v1:{\"name\":\"同名学生\"}");
        AgentClarificationMetaCodec.writeLifecycle(clarification, createdAt, turnIndex, topicGroup);
        ArrayNode array = clarification.putArray("candidates");
        for (ClarifyCandidate candidate : candidates) {
            ObjectNode node = array.addObject();
            node.put("type", candidate.type());
            node.put("id", candidate.id());
            node.put("label", candidate.label());
            if (candidate.hint() == null) {
                node.putNull("hint");
            } else {
                node.put("hint", candidate.hint());
            }
        }
        return objectMapper.writeValueAsString(root);
    }

    private int countActions(long runId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", Integer.class, runId);
        return count == null ? 0 : count;
    }
}
