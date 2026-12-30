package com.css.agent.context;

import com.css.agent.config.AgentProperties;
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
import com.css.agent.model.AgentModelUsage;
import com.css.agent.runtime.AgentPromptBuilder;
import com.css.agent.runtime.AgentRunCapacityLimiter;
import com.css.agent.runtime.AgentRunWorker;
import com.css.agent.support.AgentTestDataCleaner;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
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
 * 澄清候选生命周期与失效不拦截回归（tasks 3.2，design-detail §5 / §7.2）：
 * <ul>
 *   <li>真实只读工具产生澄清候选后，助手消息 meta_json.clarification 写入可解析生命周期字段；</li>
 *   <li>TTL 过期 / 跨话题 / 超轮次候选失效后不注入下一轮模型提示，也不拦截合法 PREPARE 写工具；</li>
 *   <li>有效候选仍按既有策略拒绝不在候选集合内的引用（回归对照）；</li>
 *   <li>候选失效不修改或删除历史 meta_json。</li>
 * </ul>
 * 使用隔离库 course_scheduling_test_w2；模型客户端由 Mockito 脚本替代，工具执行器使用真实实现。
 */
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/course_scheduling_test_w2?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true",
        "app.agent.enabled=true",
        "app.agent.base-url=https://api.example.com/v1",
        "app.agent.api-key=sk-w2-lifecycle-test-fake",
        "app.agent.model=fake-model",
        "app.agent.allowed-base-urls=https://api.example.com/v1",
        "app.agent.retry-backoff-ms=0",
        "app.agent.heartbeat-ms=60000"
})
class AgentClarificationLifecycleApiTest extends AbstractApiTest {

    private static final long TEACHER = 970021L;
    private static final String PHONE = "13800097021";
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
        jdbcTemplate.update("INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city) VALUES (?, ?, 'x', 'W2生命周期测试教师', '')",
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
    void clarificationMetaContainsLifecycleFields() throws Exception {
        String duplicateName = "生命周期同名生A";
        StudentDetailVO first = createStudent(duplicateName);
        StudentDetailVO second = createStudent(duplicateName);
        String expectedFingerprint = expectedSearchFingerprint(duplicateName);

        when(modelClient.complete(any())).thenReturn(
                new AgentModelResponse(null, List.of(new AgentModelToolCall("call_search_dup_1", "student_search",
                        "{\"name\":\"" + duplicateName + "\"}")), "tool_calls", AgentModelUsage.of(60, 30, 90)),
                new AgentModelResponse("找到两名同名学生，请确认是哪一位。", List.of(), "stop",
                        AgentModelUsage.of(40, 20, 60)));

        AgentConversation conversation = insertConversation(TEACHER, "admin");
        AgentRun run = insertRun(conversation.getId(), TEACHER, "admin", "RUNNING");
        insertMessage(conversation.getId(), run.getId(), TEACHER, "USER",
                "查一下叫" + duplicateName + "的学生档案", null);

        runWorker(run.getId());

        AgentRun finished = runMapper.selectById(run.getId());
        assertEquals("COMPLETED", finished.getStatus());
        assertNotNull(finished.getFinalMessageId());
        AgentMessage assistant = messageMapper.selectById(finished.getFinalMessageId());
        assertEquals("ASSISTANT", assistant.getRole());
        assertNotNull(assistant.getMetaJson(), "产生澄清候选的助手消息必须写入 meta_json");

        JsonNode clarification = objectMapper.readTree(assistant.getMetaJson()).path("clarification");
        assertTrue(clarification.isObject(), "meta_json 应包含 clarification 块: " + assistant.getMetaJson());
        assertEquals("student_search", clarification.path("sourceTool").asText());
        assertEquals(expectedFingerprint, clarification.path("queryFingerprint").asText(),
                "queryFingerprint 应保持只读工具生成的原值");

        JsonNode candidates = clarification.path("candidates");
        assertEquals(2, candidates.size(), "原候选列表数量不变");
        Set<Long> candidateIds = new HashSet<>();
        for (JsonNode candidate : candidates) {
            assertEquals("STUDENT", candidate.path("type").asText());
            candidateIds.add(candidate.path("id").asLong());
            assertTrue(candidate.path("label").asText().contains(duplicateName),
                    "候选标签应保持工具生成的短标签: " + candidate.path("label").asText());
        }
        assertEquals(Set.of(first.id(), second.id()), candidateIds, "候选 ID 应保持原值");

        assertTrue(clarification.path("createdAt").isTextual(), "clarification.createdAt 必须为文本");
        assertNotNull(AgentClarificationMetaCodec.parseCreatedAt(clarification.path("createdAt").asText()),
                "createdAt 必须为可解析的 yyyy-MM-dd HH:mm:ss");
        assertTrue(clarification.path("turnIndex").isIntegralNumber(), "clarification.turnIndex 必须为整数");
        assertTrue(clarification.path("turnIndex").asInt() >= 1, "turnIndex 必须为正整数");
        assertEquals(1, clarification.path("turnIndex").asInt(), "首条用户消息轮次应为 1");
        assertEquals("STUDENT", clarification.path("topicGroup").asText(), "topicGroup 应由 sourceTool 推导为 STUDENT");
    }

    @Test
    void expiredOrTopicSwitchedCandidateNotInjectedIntoNextPrompt() throws Exception {
        String candidateLabel = "生命周期注入检测候选甲";
        List<ClarifyCandidate> candidates = List.of(
                new ClarifyCandidate("STUDENT", 880101L, candidateLabel, "同名"));
        LocalDateTime now = LocalDateTime.now(SHANGHAI);

        // 1) TTL 过期：即使当前消息与候选同话题，也不得注入下一轮提示
        AgentModelRequest expiredRequest = runWithHistoricalCandidate(
                "查一下王小明学生档案信息",
                "查一下王小明学生档案信息",
                candidateMetaJson(now.minusDays(1), 1, "STUDENT", candidates));
        assertNoCandidateInjected(expiredRequest, candidateLabel);

        // 2) 跨话题：TTL 内且轮次差合法，但当前消息命中 TEACHING，与 STUDENT 候选冲突 → 失效
        AgentModelRequest topicSwitchedRequest = runWithHistoricalCandidate(
                "查一下叫王小明学生档案信息",
                "本月排课统计",
                candidateMetaJson(now.minusSeconds(30), 1, "STUDENT", candidates));
        assertNoCandidateInjected(topicSwitchedRequest, candidateLabel);

        // 3) 超轮次：TTL 内且当前消息仍命中 STUDENT（话题一致），但候选 ASSISTANT 之后又追加 USER 消息
        //    且其间无新的 ASSISTANT → 最近一条前序 ASSISTANT 仍是候选消息，gap = 1 + 追加条数 > clarificationMaxTurns → 失效
        int extraUserTurns = Math.max(1, agentProperties.getClarificationMaxTurns());
        List<String> extraUserMessages = new ArrayList<>();
        for (int i = 0; i < extraUserTurns; i++) {
            extraUserMessages.add("查一下这个学生的档案信息");
        }
        AgentModelRequest overMaxTurnsRequest = runWithHistoricalCandidate(
                "查一下王小明学生档案信息",
                extraUserMessages,
                "查一下王小明学生档案信息",
                candidateMetaJson(now.minusSeconds(30), 1, "STUDENT", candidates));
        assertNoCandidateInjected(overMaxTurnsRequest, candidateLabel);
    }

    @Test
    void invalidCandidateDoesNotBlockPrepareActionForOwnedStudent() throws Exception {
        StudentDetailVO target = createStudent("生命周期目标生B");
        List<ClarifyCandidate> historicalCandidates = List.of(
                new ClarifyCandidate("STUDENT", 880201L, "生命周期同名候选甲", "同名"),
                new ClarifyCandidate("STUDENT", 880202L, "生命周期同名候选乙", "同名"));
        LocalDateTime now = LocalDateTime.now(SHANGHAI);
        String currentMessage = "把学生 " + target.name() + " 的档案备注改为 已核实备注";

        // 1) 失效候选（TTL 过期，且候选不含目标学生 ID）：合法 PREPARE 不被 CANDIDATE_NOT_ALLOWED 拦截
        AgentRun invalidRun = runPrepareWithCandidate(
                candidateMetaJson(now.minusDays(1), 1, "STUDENT", historicalCandidates), currentMessage, target);
        assertEquals("WAITING_CONFIRMATION", invalidRun.getStatus(),
                "候选失效后合法学生的 PREPARE 应生成 PROPOSED 动作并进入确认态");
        Map<String, Object> invalidAction = jdbcTemplate.queryForMap(
                "SELECT kind, status, mode, target_id FROM css_agent_action WHERE run_id = ?", invalidRun.getId());
        assertEquals("STUDENT_UPDATE", invalidAction.get("kind"));
        assertEquals("PROPOSED", invalidAction.get("status"));
        assertEquals("EXECUTABLE", invalidAction.get("mode"));
        assertEquals(target.id().longValue(), ((Number) invalidAction.get("target_id")).longValue());
        assertEquals(1, countActions(invalidRun.getId()));
        assertEquals("原备注", studentService.detail(TEACHER, target.id()).remark(), "动作预览不得修改业务数据");
        String invalidToolStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM css_agent_tool_call WHERE run_id = ? AND tool_name = ?",
                String.class, invalidRun.getId(), "prepare_student_update");
        assertEquals("SUCCEEDED", invalidToolStatus);
        String invalidToolErrorCode = jdbcTemplate.queryForObject(
                "SELECT error_code FROM css_agent_tool_call WHERE run_id = ? AND tool_name = ?",
                String.class, invalidRun.getId(), "prepare_student_update");
        assertNull(invalidToolErrorCode);
        assertFalse(eventsContainErrorCode(invalidRun.getId(), "CANDIDATE_NOT_ALLOWED"),
                "失效候选不得返回 CANDIDATE_NOT_ALLOWED");

        // 2) 回归对照：有效候选（TTL 内、同话题、gap=1）且候选不含目标学生 ID → 仍被既有策略拒绝
        AgentRun validRun = runPrepareWithCandidate(
                candidateMetaJson(now.minusSeconds(30), 1, "STUDENT", historicalCandidates), currentMessage, target);
        assertEquals("COMPLETED", validRun.getStatus(), "有效候选拒绝写工具后按既有流程做无工具解释并完成");
        assertEquals(0, countActions(validRun.getId()), "有效候选不匹配时不得生成动作");
        String validToolStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM css_agent_tool_call WHERE run_id = ? AND tool_name = ?",
                String.class, validRun.getId(), "prepare_student_update");
        assertEquals("FAILED", validToolStatus);
        String validToolErrorCode = jdbcTemplate.queryForObject(
                "SELECT error_code FROM css_agent_tool_call WHERE run_id = ? AND tool_name = ?",
                String.class, validRun.getId(), "prepare_student_update");
        assertEquals("CANDIDATE_NOT_ALLOWED", validToolErrorCode);
        assertNotNull(validRun.getFinalMessageId());
        assertEquals("原备注", studentService.detail(TEACHER, target.id()).remark());
    }

    @Test
    void historicalMetaJsonRemainsAfterInvalidation() throws Exception {
        String candidateLabel = "生命周期历史保留候选丙";
        List<ClarifyCandidate> candidates = List.of(
                new ClarifyCandidate("STUDENT", 880301L, candidateLabel, "同名"));
        String originalMeta = candidateMetaJson(LocalDateTime.now(SHANGHAI).minusDays(1), 1, "STUDENT", candidates);
        List<AgentModelRequest> requests = stubPlainTextAnswer();

        AgentConversation conversation = insertConversation(TEACHER, "admin");
        AgentRun previous = insertRun(conversation.getId(), TEACHER, "admin", "COMPLETED");
        insertMessage(conversation.getId(), previous.getId(), TEACHER, "USER", "查一下叫王小明学生信息", null);
        AgentMessage historical = insertMessage(conversation.getId(), previous.getId(), TEACHER, "ASSISTANT",
                "存在同名学生，请确认是哪一位。", originalMeta);

        // 新运行触发失效（过期候选）；历史行不得被清理或改写
        AgentRun run = insertRun(conversation.getId(), TEACHER, "admin", "RUNNING");
        insertMessage(conversation.getId(), run.getId(), TEACHER, "USER", "本月排课统计", null);
        runWorker(run.getId());

        assertEquals("COMPLETED", runMapper.selectById(run.getId()).getStatus());
        AgentMessage reloaded = messageMapper.selectById(historical.getId());
        assertNotNull(reloaded.getMetaJson(), "候选失效不得清空历史 meta_json");
        assertEquals(originalMeta, reloaded.getMetaJson(), "候选失效不得改写历史 meta_json");
        assertEquals("存在同名学生，请确认是哪一位。", reloaded.getContent());
        assertEquals(1, requests.size());
        assertNoCandidateInjected(requests.get(0), candidateLabel);
    }

    // ------------------------------------------------------------------ scenario helpers

    private AgentModelRequest runWithHistoricalCandidate(String priorUserMessage, String currentUserMessage,
                                                         String candidateMetaJson) {
        return runWithHistoricalCandidate(priorUserMessage, List.of(), currentUserMessage, candidateMetaJson);
    }

    /**
     * 在候选 ASSISTANT 与当前 USER 之间追加若干历史 USER 消息（其间不插 ASSISTANT），
     * 用于构造 turnIndex 有效而轮次差 gap 超出 maxTurns 的失效场景。
     */
    private AgentModelRequest runWithHistoricalCandidate(String priorUserMessage, List<String> extraUserMessages,
                                                         String currentUserMessage, String candidateMetaJson) {
        List<AgentModelRequest> requests = stubPlainTextAnswer();
        AgentConversation conversation = insertConversation(TEACHER, "admin");
        AgentRun previous = insertRun(conversation.getId(), TEACHER, "admin", "COMPLETED");
        insertMessage(conversation.getId(), previous.getId(), TEACHER, "USER", priorUserMessage, null);
        insertMessage(conversation.getId(), previous.getId(), TEACHER, "ASSISTANT",
                "存在同名学生，请确认是哪一位。", candidateMetaJson);
        for (String extraUserMessage : extraUserMessages) {
            insertMessage(conversation.getId(), previous.getId(), TEACHER, "USER", extraUserMessage, null);
        }
        AgentRun run = insertRun(conversation.getId(), TEACHER, "admin", "RUNNING");
        insertMessage(conversation.getId(), run.getId(), TEACHER, "USER", currentUserMessage, null);

        runWorker(run.getId());

        assertEquals("COMPLETED", runMapper.selectById(run.getId()).getStatus());
        assertEquals(1, requests.size());
        return requests.get(0);
    }

    private AgentRun runPrepareWithCandidate(String candidateMetaJson, String currentMessage,
                                             StudentDetailVO target) throws Exception {
        reset(modelClient);
        doAnswer(inv -> modelClient.complete(inv.getArgument(0)))
                .when(modelClient).complete(any(), any());
        when(modelClient.complete(any())).thenReturn(
                new AgentModelResponse(null, List.of(new AgentModelToolCall("call_prepare_" + UUID.randomUUID(),
                        "prepare_student_update",
                        "{\"studentId\":" + target.id() + ",\"remark\":\"已核实备注\"}")),
                        "tool_calls", AgentModelUsage.of(50, 25, 75)),
                new AgentModelResponse("该操作未通过校验，请重新查询后再试。", List.of(), "stop",
                        AgentModelUsage.of(30, 10, 40)));

        AgentConversation conversation = insertConversation(TEACHER, "admin");
        AgentRun previous = insertRun(conversation.getId(), TEACHER, "admin", "COMPLETED");
        insertMessage(conversation.getId(), previous.getId(), TEACHER, "USER", "查一下叫生命周期同名学生", null);
        insertMessage(conversation.getId(), previous.getId(), TEACHER, "ASSISTANT",
                "存在同名学生，请确认是哪一位。", candidateMetaJson);
        AgentRun run = insertRun(conversation.getId(), TEACHER, "admin", "RUNNING");
        insertMessage(conversation.getId(), run.getId(), TEACHER, "USER", currentMessage, null);

        runWorker(run.getId());
        return runMapper.selectById(run.getId());
    }

    private List<AgentModelRequest> stubPlainTextAnswer() {
        reset(modelClient);
        doAnswer(inv -> modelClient.complete(inv.getArgument(0)))
                .when(modelClient).complete(any(), any());
        List<AgentModelRequest> requests = new ArrayList<>();
        when(modelClient.complete(any())).thenAnswer(invocation -> {
            requests.add(invocation.getArgument(0));
            return new AgentModelResponse("已收到。", List.of(), "stop", AgentModelUsage.of(10, 5, 15));
        });
        return requests;
    }

    // ------------------------------------------------------------------ assertions & data helpers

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

    private String candidateMetaJson(LocalDateTime createdAt, int turnIndex, String topicGroup,
                                     List<ClarifyCandidate> candidates) throws Exception {
        ObjectNode root = objectMapper.createObjectNode();
        ObjectNode clarification = root.putObject("clarification");
        clarification.put("sourceTool", "student_search");
        clarification.put("queryFingerprint", "student_search:v1:{\"name\":\"王小明\"}");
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

    private AgentConversation insertConversation(long teacherId, String area) {
        AgentConversation conversation = new AgentConversation();
        conversation.setTeacherId(teacherId);
        conversation.setArea(area);
        conversation.setTitle("W2 澄清生命周期测试会话");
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
        run.setClientRequestId("lifecycle-" + UUID.randomUUID());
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
                "测试家长", "13900001234", "测试学校", "原备注",
                List.of(new PriceItemRequest(subjectId, 12000))));
    }

    private String expectedSearchFingerprint(String name) throws Exception {
        Map<String, Object> map = new TreeMap<>();
        map.put("tool", "student_search");
        map.put("name", name);
        map.put("status", "");
        map.put("gradeCode", "");
        map.put("page", 1);
        map.put("size", 20);
        return "student_search:v1:" + objectMapper.writeValueAsString(map);
    }

    private int countActions(long runId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_agent_action WHERE run_id = ?", Integer.class, runId);
        return count == null ? 0 : count;
    }

    private boolean eventsContainErrorCode(long runId, String errorCode) {
        List<String> payloads = jdbcTemplate.queryForList(
                "SELECT payload_json FROM css_agent_run_event WHERE run_id = ?", String.class, runId);
        for (String payload : payloads) {
            if (payload != null && payload.contains(errorCode)) {
                return true;
            }
        }
        return false;
    }
}
