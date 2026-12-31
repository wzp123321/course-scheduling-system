package com.css.agent.context;

import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentMessage;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.AgentToolRegistry;
import com.css.agent.tool.AgentToolRouteSelector;
import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ClarifyCandidateBlock;
import com.css.agent.tool.ToolType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 澄清候选生命周期加载器（design-detail §5.3 / §7.1）：TTL、轮次差、话题与指代、旧格式失效、
 * 最近一条 ASSISTANT 消息、严格解析与 USER 轮次统计。纯单测，不启动 Spring、不连库。
 */
class AgentClarificationLoaderTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 27, 14, 0, 0);
    private static final Clock CLOCK = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
    private static final String FINGERPRINT = "student_search:v1:{\"name\":\"王小明\"}";
    private static final String STUDENT_MESSAGE = "查一下王小明学生档案信息";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private AgentProperties props(int ttlSeconds, int maxTurns) {
        AgentProperties properties = new AgentProperties();
        properties.setClarificationTtlSeconds(ttlSeconds);
        properties.setClarificationMaxTurns(maxTurns);
        return properties;
    }

    private List<ClarifyCandidate> defaultCandidates() {
        return List.of(
                new ClarifyCandidate("STUDENT", 12L, "王小明（三年级，状态：在读）", "2024-09 入学"),
                new ClarifyCandidate("STUDENT", 18L, "王小明（五年级，状态：在读）", "同名"));
    }

    private String at(LocalDateTime time) {
        return AgentClarificationMetaCodec.formatCreatedAt(time);
    }

    /** 构造 meta_json；传 null 表示省略该字段（用于旧格式/缺字段用例）。 */
    private String metaJson(String createdAt, Integer turnIndex, String topicGroup, List<ClarifyCandidate> candidates) {
        return metaJson(createdAt, turnIndex, topicGroup, candidates, null);
    }

    /** 构造 meta_json（可附带可选 selectionMode）。 */
    private String metaJson(String createdAt, Integer turnIndex, String topicGroup, List<ClarifyCandidate> candidates,
                            String selectionMode) {
        ObjectNode root = objectMapper.createObjectNode();
        ObjectNode clarification = root.putObject("clarification");
        clarification.put("sourceTool", "student_search");
        clarification.put("queryFingerprint", FINGERPRINT);
        ArrayNode array = clarification.putArray("candidates");
        for (ClarifyCandidate candidate : candidates) {
            ObjectNode node = array.addObject();
            node.put("type", candidate.type());
            node.put("id", candidate.id());
            node.put("label", candidate.label());
            if (candidate.hint() != null) {
                node.put("hint", candidate.hint());
            }
        }
        if (createdAt != null) {
            clarification.put(AgentClarificationMetaCodec.F_CREATED_AT, createdAt);
        }
        if (turnIndex != null) {
            clarification.put(AgentClarificationMetaCodec.F_TURN_INDEX, turnIndex);
        }
        if (topicGroup != null) {
            clarification.put(AgentClarificationMetaCodec.F_TOPIC_GROUP, topicGroup);
        }
        if (selectionMode != null) {
            clarification.put(AgentClarificationMetaCodec.F_SELECTION_MODE, selectionMode);
        }
        try {
            return objectMapper.writeValueAsString(root);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private AgentClarificationLoader newLoader(AgentMessageMapper mapper, AgentToolRouteSelector selector,
                                               AgentProperties properties) {
        return new AgentClarificationLoader(mapper, objectMapper, properties, selector, CLOCK);
    }

    /** 构造仅包含指定名称/类型工具的注册表替身。 */
    private AgentToolRegistry registryWithTool(String name, ToolType type) {
        AgentToolRegistry registry = mock(AgentToolRegistry.class);
        when(registry.find(any())).thenReturn(Optional.empty());
        AgentTool tool = new AgentTool(name, name, name, AgentToolGroup.STUDENT, type,
                Set.of(), objectMapper.createObjectNode(), null);
        when(registry.find(name)).thenReturn(Optional.of(tool));
        return registry;
    }

    private AgentClarificationContext load(AgentProperties properties, String metaJson, String currentMessage,
                                           Set<AgentToolGroup> detectedGroups, long userTurnCount) {
        AgentMessageMapper mapper = mock(AgentMessageMapper.class);
        AgentToolRouteSelector selector = mock(AgentToolRouteSelector.class);
        AgentMessage assistant = new AgentMessage();
        assistant.setId(100L);
        assistant.setConversationId(1L);
        assistant.setTeacherId(2L);
        assistant.setRole("ASSISTANT");
        assistant.setMetaJson(metaJson);
        when(mapper.selectOne(any())).thenReturn(assistant);
        when(mapper.selectCount(any())).thenReturn(userTurnCount);
        when(selector.detectGroups(any(), any())).thenReturn(detectedGroups);
        return newLoader(mapper, selector, properties)
                .loadBefore(1L, 2L, currentMessage, AgentPageContext.empty(), 200L);
    }

    private AgentClarificationContext load(String metaJson, String currentMessage,
                                           Set<AgentToolGroup> detectedGroups, long userTurnCount) {
        return load(props(600, 1), metaJson, currentMessage, detectedGroups, userTurnCount);
    }

    @Test
    void nextTurnSameTopicWithinTtlAndMaxTurnsReturnsCandidates() {
        String meta = metaJson(at(NOW.minusSeconds(60)), 1, "STUDENT", defaultCandidates());

        AgentClarificationContext context = load(meta, STUDENT_MESSAGE, Set.of(AgentToolGroup.STUDENT), 2L);

        assertFalse(context.isEmpty());
        assertEquals(2, context.candidates().size());
        assertEquals(NOW.minusSeconds(60), context.createdAt());
        assertEquals(1, context.turnIndex());
        assertEquals("STUDENT", context.topicGroup());
        assertEquals("student_search", context.sourceTool());
        assertEquals(FINGERPRINT, context.queryFingerprint());

        ClarifyCandidateBlock block = context.toBlock();
        assertEquals("student_search", block.sourceTool());
        assertEquals(FINGERPRINT, block.queryFingerprint());
        assertEquals(context.candidates(), block.candidates());
    }

    @Test
    void ttlBoundaryExpiresAfterConfiguredSeconds() {
        String currentMessage = STUDENT_MESSAGE;
        Set<AgentToolGroup> groups = Set.of(AgentToolGroup.STUDENT);

        // age == TTL（600 秒）仍有效
        AgentClarificationContext atBoundary = load(
                metaJson(at(NOW.minusSeconds(600)), 1, "STUDENT", defaultCandidates()), currentMessage, groups, 2L);
        assertFalse(atBoundary.isEmpty());

        // age == TTL + 1 失效
        AgentClarificationContext expired = load(
                metaJson(at(NOW.minusSeconds(601)), 1, "STUDENT", defaultCandidates()), currentMessage, groups, 2L);
        assertTrue(expired.isEmpty());

        // createdAt 晚于当前时钟（age < 0）失效
        AgentClarificationContext future = load(
                metaJson(at(NOW.plusSeconds(1)), 1, "STUDENT", defaultCandidates()), currentMessage, groups, 2L);
        assertTrue(future.isEmpty());
    }

    @Test
    void turnGapBoundaryAndMaxTurnsZeroDisableReuse() {
        String meta = metaJson(at(NOW.minusSeconds(10)), 1, "STUDENT", defaultCandidates());
        Set<AgentToolGroup> groups = Set.of(AgentToolGroup.STUDENT);

        // gap = 1 有效
        assertFalse(load(meta, STUDENT_MESSAGE, groups, 2L).isEmpty());

        // gap = 2 且 maxTurns = 1 失效
        assertTrue(load(meta, STUDENT_MESSAGE, groups, 3L).isEmpty());

        // gap = 0 失效
        assertTrue(load(meta, STUDENT_MESSAGE, groups, 1L).isEmpty());

        // maxTurns = 0 禁用候选复用，即使 gap = 1 也失效
        assertTrue(load(props(600, 0), meta, STUDENT_MESSAGE, groups, 2L).isEmpty());
    }

    @Test
    void topicSwitchReturnsEmpty() {
        String meta = metaJson(at(NOW.minusSeconds(10)), 1, "STUDENT", defaultCandidates());

        AgentClarificationContext teaching = load(meta, "本月排课统计", Set.of(AgentToolGroup.TEACHING), 2L);
        assertTrue(teaching.isEmpty());

        AgentClarificationContext finance = load(meta, "本月收费单汇总", Set.of(AgentToolGroup.FINANCE), 2L);
        assertTrue(finance.isEmpty());
    }

    @Test
    void pureReferenceCueWithoutNewTopicKeepsCandidate() {
        String meta = metaJson(at(NOW.minusSeconds(10)), 1, "STUDENT", defaultCandidates());

        // detectGroups 未命中任何分组，但消息含明确指代词 → 视为延续候选话题
        assertFalse(load(meta, "第一位", Set.of(), 2L).isEmpty());
        assertFalse(load(meta, "上面那个", Set.of(), 2L).isEmpty());

        // detectGroups 命中原话题分组 → 通过
        assertFalse(load(meta, STUDENT_MESSAGE, Set.of(AgentToolGroup.STUDENT), 2L).isEmpty());
    }

    @Test
    void unrelatedOrUncertainMessageInvalidatesCandidate() {
        String meta = metaJson(at(NOW.minusSeconds(10)), 1, "STUDENT", defaultCandidates());

        // 无关键词且无指代词 → 不确定，按切换失效
        assertTrue(load(meta, "你好", Set.of(), 2L).isEmpty());
        // 空白消息 / null 消息 → 失效
        assertTrue(load(meta, "   ", Set.of(), 2L).isEmpty());
        assertTrue(load(meta, null, Set.of(), 2L).isEmpty());
    }

    @Test
    void legacyMetaWithoutLifecycleFieldsReturnsEmpty() {
        Set<AgentToolGroup> groups = Set.of(AgentToolGroup.STUDENT);
        List<ClarifyCandidate> candidates = defaultCandidates();

        assertTrue(load(metaJson(null, 1, "STUDENT", candidates), STUDENT_MESSAGE, groups, 2L).isEmpty());
        assertTrue(load(metaJson(at(NOW.minusSeconds(10)), null, "STUDENT", candidates), STUDENT_MESSAGE, groups, 2L).isEmpty());
        assertTrue(load(metaJson(at(NOW.minusSeconds(10)), 1, null, candidates), STUDENT_MESSAGE, groups, 2L).isEmpty());

        // 旧 v1 结构（无生命周期三字段）
        String legacy = "{\"clarification\":{\"sourceTool\":\"student_search\",\"queryFingerprint\":\"fp\","
                + "\"candidates\":[{\"type\":\"STUDENT\",\"id\":12,\"label\":\"王小明\"}]}}";
        assertTrue(load(legacy, STUDENT_MESSAGE, groups, 2L).isEmpty());

        // 非法话题分组、非正轮次、非法时间格式
        assertTrue(load(metaJson(at(NOW.minusSeconds(10)), 1, "UNKNOWN", candidates), STUDENT_MESSAGE, groups, 2L).isEmpty());
        assertTrue(load(metaJson(at(NOW.minusSeconds(10)), 1, "GUIDANCE", candidates), STUDENT_MESSAGE, groups, 2L).isEmpty());
        assertTrue(load(metaJson(at(NOW.minusSeconds(10)), 0, "STUDENT", candidates), STUDENT_MESSAGE, groups, 2L).isEmpty());
        assertTrue(load(metaJson("2026/12/27 13:59:00", 1, "STUDENT", candidates), STUDENT_MESSAGE, groups, 2L).isEmpty());
    }

    @Test
    void onlyImmediatePreviousAssistantMessageIsConsidered() {
        AgentMessageMapper mapper = mock(AgentMessageMapper.class);
        AgentToolRouteSelector selector = mock(AgentToolRouteSelector.class);
        AgentMessage latest = new AgentMessage();
        latest.setId(100L);
        latest.setRole("ASSISTANT");
        latest.setMetaJson("{\"privacyNotice\":\"部分电话/地址/备注/课后记录文本已交给模型处理\"}");
        when(mapper.selectOne(any())).thenReturn(latest);
        when(mapper.selectCount(any())).thenReturn(2L);
        when(selector.detectGroups(any(), any())).thenReturn(Set.of(AgentToolGroup.STUDENT));
        AgentClarificationLoader loader = newLoader(mapper, selector, props(600, 1));

        // 最近一条 ASSISTANT 消息无 clarification → 空，不向前扫描更早消息
        assertTrue(loader.loadBefore(1L, 2L, STUDENT_MESSAGE, AgentPageContext.empty(), 200L).isEmpty());
        verify(mapper, times(1)).selectOne(any());
        verify(mapper, never()).selectList(any());

        // 最近一条 meta_json 为空同样返回空
        latest.setMetaJson(null);
        assertTrue(loader.loadBefore(1L, 2L, STUDENT_MESSAGE, AgentPageContext.empty(), 200L).isEmpty());
        verify(mapper, times(2)).selectOne(any());
        verify(mapper, never()).selectList(any());
    }

    @Test
    void parseInvalidJsonOrMissingCandidatesReturnsEmptyWithoutThrowing() {
        AgentMessageMapper mapper = mock(AgentMessageMapper.class);
        AgentToolRouteSelector selector = mock(AgentToolRouteSelector.class);
        AgentClarificationLoader loader = newLoader(mapper, selector, props(600, 1));

        assertTrue(loader.parse(null).isEmpty());
        assertTrue(loader.parse("   ").isEmpty());
        assertTrue(loader.parse("{not-json").isEmpty());
        assertTrue(loader.parse("{}").isEmpty());

        String noCandidates = "{\"clarification\":{\"sourceTool\":\"student_search\",\"queryFingerprint\":\"fp\","
                + "\"createdAt\":\"2026-12-27 13:59:00\",\"turnIndex\":1,\"topicGroup\":\"STUDENT\"}}";
        assertTrue(loader.parse(noCandidates).isEmpty());

        String invalidTypes = "{\"clarification\":{\"sourceTool\":\"student_search\",\"queryFingerprint\":\"fp\","
                + "\"createdAt\":\"2026-12-27 13:59:00\",\"turnIndex\":1,\"topicGroup\":\"STUDENT\","
                + "\"candidates\":[{\"type\":\"PARENT\",\"id\":5},{\"type\":\"STUDENT\",\"id\":0}]}}";
        assertTrue(loader.parse(invalidTypes).isEmpty());

        // 混合非法候选时跳过非法项；label 缺失回退为 type#id
        String mixed = "{\"clarification\":{\"sourceTool\":\"student_search\",\"queryFingerprint\":\"fp\","
                + "\"createdAt\":\"2026-12-27 13:59:00\",\"turnIndex\":1,\"topicGroup\":\"STUDENT\","
                + "\"candidates\":[{\"type\":\"PARENT\",\"id\":5},{\"type\":\"STUDENT\",\"id\":12},"
                + "{\"type\":\"BILL\",\"id\":-1}]}}";
        AgentClarificationContext parsed = loader.parse(mixed);
        assertFalse(parsed.isEmpty());
        assertEquals(1, parsed.candidates().size());
        assertEquals("STUDENT", parsed.candidates().get(0).type());
        assertEquals(12L, parsed.candidates().get(0).id());
        assertEquals("STUDENT#12", parsed.candidates().get(0).label());
        assertEquals("STUDENT", parsed.topicGroup());
        assertEquals(1, parsed.turnIndex());
        assertEquals(NOW.minusSeconds(60), parsed.createdAt());
    }

    @Test
    void countUserTurnsCountsOnlyUserMessagesUpToCurrent() {
        AgentMessageMapper mapper = mock(AgentMessageMapper.class);
        AgentToolRouteSelector selector = mock(AgentToolRouteSelector.class);
        AgentClarificationLoader loader = newLoader(mapper, selector, props(600, 1));

        when(mapper.selectCount(any())).thenReturn(3L);
        assertEquals(3, loader.countUserTurns(1L, 2L, 200L));

        // 无 USER 消息时至少为 1
        when(mapper.selectCount(any())).thenReturn(0L);
        assertEquals(1, loader.countUserTurns(1L, 2L, 200L));
        assertEquals(1, loader.countUserTurns(null, 2L, 200L));

        // 计数异常：公共方法不抛出返回 1；加载路径回退空候选
        when(mapper.selectCount(any())).thenThrow(new RuntimeException("db down"));
        assertEquals(1, loader.countUserTurns(1L, 2L, 200L));
        verify(mapper, times(3)).selectCount(any());

        AgentMessageMapper failingMapper = mock(AgentMessageMapper.class);
        AgentMessage assistant = new AgentMessage();
        assistant.setId(100L);
        assistant.setRole("ASSISTANT");
        assistant.setMetaJson(metaJson(at(NOW.minusSeconds(10)), 1, "STUDENT", defaultCandidates()));
        when(failingMapper.selectOne(any())).thenReturn(assistant);
        when(failingMapper.selectCount(any())).thenThrow(new RuntimeException("db down"));
        AgentToolRouteSelector selector2 = mock(AgentToolRouteSelector.class);
        when(selector2.detectGroups(any(), any())).thenReturn(Set.of(AgentToolGroup.STUDENT));
        AgentClarificationLoader failingLoader = newLoader(failingMapper, selector2, props(600, 1));
        assertTrue(failingLoader.loadBefore(1L, 2L, STUDENT_MESSAGE, AgentPageContext.empty(), 200L).isEmpty());
    }

    @Test
    void selectionModeIsOptionalAndIgnoredByLoaderAndToBlock() {
        String createdAt = at(NOW.minusSeconds(60));
        ClarifyCandidateBlock expectedBlock = new ClarifyCandidateBlock("student_search", FINGERPRINT, defaultCandidates());
        for (String mode : new String[]{null, AgentClarificationMetaCodec.MODE_SINGLE,
                AgentClarificationMetaCodec.MODE_MULTIPLE, "UNKNOWN_MODE"}) {
            String meta = metaJson(createdAt, 1, "STUDENT", defaultCandidates(), mode);
            if (mode == null) {
                assertFalse(meta.contains(AgentClarificationMetaCodec.F_SELECTION_MODE));
            } else {
                assertTrue(meta.contains("\"" + AgentClarificationMetaCodec.F_SELECTION_MODE + "\":\"" + mode + "\""));
            }
            AgentClarificationContext context = load(meta, STUDENT_MESSAGE, Set.of(AgentToolGroup.STUDENT), 2L);
            assertFalse(context.isEmpty());
            assertEquals(2, context.candidates().size());
            assertEquals(expectedBlock, context.toBlock());
        }
    }

    @Test
    void selectionModeOfDetectsBatchArgumentsFromReadOnlyTools() {
        ClarifyCandidateBlock block = new ClarifyCandidateBlock("student_search", FINGERPRINT, defaultCandidates());
        AgentToolRegistry readOnly = registryWithTool("student_search", ToolType.READ_ONLY);
        assertEquals(AgentClarificationMetaCodec.MODE_MULTIPLE,
                AgentClarificationMetaCodec.selectionModeOf(block, Map.of("studentIds", List.of(12L, 18L)), readOnly));
        assertEquals(AgentClarificationMetaCodec.MODE_MULTIPLE,
                AgentClarificationMetaCodec.selectionModeOf(block, Map.of("slotIds", List.of(1L, 2L)), readOnly));
        assertEquals(AgentClarificationMetaCodec.MODE_MULTIPLE,
                AgentClarificationMetaCodec.selectionModeOf(block, Map.of("ids", new long[]{1L, 2L}), readOnly));
        assertEquals(AgentClarificationMetaCodec.MODE_MULTIPLE,
                AgentClarificationMetaCodec.selectionModeOf(block, Map.of("queries",
                        List.of(Map.of("name", "王小明"), Map.of("name", "王小明"))), readOnly));
        // 普通标量参数（无法构成批量特征）按 SINGLE 处理
        assertEquals(AgentClarificationMetaCodec.MODE_SINGLE,
                AgentClarificationMetaCodec.selectionModeOf(block, Map.of("name", "王小明", "status", "在读"), readOnly));
        assertEquals(AgentClarificationMetaCodec.MODE_SINGLE,
                AgentClarificationMetaCodec.selectionModeOf(block,
                        Map.of("studentId", 12L, "fields", List.of("name", "gradeCode")), readOnly));

        assertNull(AgentClarificationMetaCodec.selectionModeOf(block, null, readOnly));
        assertNull(AgentClarificationMetaCodec.selectionModeOf(block, Map.of(), readOnly));
        assertNull(AgentClarificationMetaCodec.selectionModeOf(null, Map.of("studentIds", List.of(12L)), readOnly));
    }

    @Test
    void selectionModeOfRejectsNonReadOnlyOrUnknownSourceTool() {
        ClarifyCandidateBlock block = new ClarifyCandidateBlock("student_search", FINGERPRINT, defaultCandidates());
        Map<String, ?> batchArgs = Map.of("studentIds", List.of(12L, 18L));

        // 非只读工具（PREPARE/GUIDE）不参与候选选择模式判定
        assertNull(AgentClarificationMetaCodec.selectionModeOf(block, batchArgs,
                registryWithTool("student_search", ToolType.PREPARE)));
        assertNull(AgentClarificationMetaCodec.selectionModeOf(block, batchArgs,
                registryWithTool("student_search", ToolType.GUIDE)));
        // 未知工具或缺少注册表无法判定只读性
        assertNull(AgentClarificationMetaCodec.selectionModeOf(block, batchArgs,
                registryWithTool("schedule_prepare", ToolType.READ_ONLY)));
        assertNull(AgentClarificationMetaCodec.selectionModeOf(block, batchArgs, null));
    }

    @Test
    void writeLifecycleOverloadWritesOptionalSelectionMode() {
        ObjectNode legacy = objectMapper.createObjectNode();
        AgentClarificationMetaCodec.writeLifecycle(legacy, NOW.minusSeconds(60), 1, "STUDENT");
        assertFalse(legacy.has(AgentClarificationMetaCodec.F_SELECTION_MODE));

        ObjectNode multiple = objectMapper.createObjectNode();
        AgentClarificationMetaCodec.writeLifecycle(multiple, NOW.minusSeconds(60), 1, "STUDENT",
                AgentClarificationMetaCodec.MODE_MULTIPLE);
        assertEquals(AgentClarificationMetaCodec.MODE_MULTIPLE,
                multiple.get(AgentClarificationMetaCodec.F_SELECTION_MODE).asText());
        assertEquals("STUDENT", multiple.get(AgentClarificationMetaCodec.F_TOPIC_GROUP).asText());
        assertEquals(1, multiple.get(AgentClarificationMetaCodec.F_TURN_INDEX).asInt());
        assertEquals(at(NOW.minusSeconds(60)), multiple.get(AgentClarificationMetaCodec.F_CREATED_AT).asText());

        ObjectNode absent = objectMapper.createObjectNode();
        AgentClarificationMetaCodec.writeLifecycle(absent, NOW.minusSeconds(60), 1, "STUDENT", null);
        assertTrue(absent.get(AgentClarificationMetaCodec.F_SELECTION_MODE).isNull());
    }
}
