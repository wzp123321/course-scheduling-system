package com.css.agent.policy;

import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.AgentToolSchemas;
import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ToolCallException;
import com.css.agent.tool.ToolErrorCode;
import com.css.agent.tool.ToolOutcome;
import com.css.agent.tool.ToolType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 数据出域/隐私元数据/澄清候选/引导路由白名单（tasks 3.5）。
 */
class AgentEgressPolicyTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AgentDataEgressPolicy egress = new AgentDataEgressPolicy();

    // ------------------------------------------------------------------ egress

    @Test
    void phoneAndAddressAreMaskedByDefault() {
        assertEquals("138****1234", egress.maskPhone("13812341234"));
        assertEquals("****", egress.maskPhone("1234"));
        assertEquals("", egress.maskPhone("  "));
        assertNull(egress.maskPhone(null));
        assertEquals("北京市朝阳区…", egress.maskAddress("北京市朝阳区建国路88号"));
        assertEquals("北京…", egress.maskAddress("北京"));
        assertNull(egress.maskAddress(null));
        assertEquals("", egress.maskAddress(""));
    }

    @Test
    void snippetCountsUnicodeCodePointsAndMarksTruncation() {
        String four = "\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00";
        assertEquals(four, egress.snippet(four, 4));
        assertEquals("\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00…", egress.snippet(four, 3));
        assertNull(egress.snippet(null, 3));
        assertEquals("", egress.snippet("abc", 0));
    }

    @Test
    void onlyExplicitDedicatedToolsAreSensitive() {
        assertTrue(egress.isSensitiveTool("student_contact_get", objectMapper.createObjectNode()));
        assertTrue(egress.isSensitiveTool("student_remark_get", null));
        assertTrue(egress.isSensitiveTool("lesson_note_get", null));
        assertFalse(egress.isSensitiveTool("student_operation_logs", objectMapper.createObjectNode()));
        ObjectNode includeRemark = objectMapper.createObjectNode().put("includeRemark", true);
        assertTrue(egress.isSensitiveTool("student_operation_logs", includeRemark));
        assertTrue(egress.explicitlyRequestsSensitive(includeRemark));
        assertFalse(egress.explicitlyRequestsSensitive(objectMapper.createObjectNode()));
        assertFalse(egress.isSensitiveTool("student_get", includeRemark));
        assertFalse(egress.isSensitiveTool(null, includeRemark));
        assertTrue(egress.isSensitiveCategory(AgentDataEgressPolicy.CATEGORY_STUDENT_CONTACT));
        assertTrue(egress.isSensitiveCategory(AgentDataEgressPolicy.CATEGORY_LESSON_NOTE));
        assertFalse(egress.isSensitiveCategory("OTHER"));
    }

    @Test
    void privacyMetaFlagIsWrittenAndNoticeRemovedWhenNotSensitive() {
        AgentPrivacyMetaPolicy privacy = new AgentPrivacyMetaPolicy();
        ObjectNode existing = objectMapper.createObjectNode().put("some", "value");
        ObjectNode marked = privacy.apply(existing, true);
        assertTrue(marked.get("sentSensitiveData").asBoolean());
        assertEquals(AgentPrivacyMetaPolicy.PRIVACY_NOTICE, marked.get("privacyNotice").asText());
        assertEquals("value", marked.get("some").asText());
        assertTrue(privacy.sentSensitiveData(marked));

        ObjectNode cleared = privacy.apply(marked, false);
        assertFalse(cleared.get("sentSensitiveData").asBoolean());
        assertFalse(cleared.has("privacyNotice"));
        assertFalse(privacy.sentSensitiveData(null));

        ObjectNode sensitive = privacy.sensitiveMeta();
        assertTrue(sensitive.get("sentSensitiveData").asBoolean());
        assertTrue(sensitive.get("privacyNotice").asText().contains("模型"));
    }

    // ------------------------------------------------------------------ clarification

    private AgentTool tool(ToolType type) {
        return new AgentTool("student_pause", "暂停学生", "说明", AgentToolGroup.STUDENT, type,
                Set.of(AgentArea.ADMIN), AgentToolSchemas.emptySchema(),
                (ctx, args) -> ToolOutcome.success(objectMapper.createObjectNode()));
    }

    @Test
    void prepareAndGuideReferencesMustBeWithinActiveCandidates() {
        AgentClarificationPolicy policy = new AgentClarificationPolicy();
        AgentToolContext ctx = AgentToolContext.builder()
                .teacherId(1L).area(AgentArea.ADMIN)
                .activeCandidates(List.of(new ClarifyCandidate("STUDENT", 10L, "张三", "高一")))
                .build();
        ObjectNode inside = objectMapper.createObjectNode().put("studentId", 10);
        ObjectNode outside = objectMapper.createObjectNode().put("studentId", 11);

        policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE), inside);
        ToolCallException ex = assertThrows(ToolCallException.class,
                () -> policy.assertReferenceAllowed(ctx, tool(ToolType.GUIDE), outside));
        assertEquals(ToolErrorCode.CANDIDATE_NOT_ALLOWED, ex.code());
        // READ_ONLY 不限制；不同候选类型不误伤
        policy.assertReferenceAllowed(ctx, tool(ToolType.READ_ONLY), outside);
        policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE),
                objectMapper.createObjectNode().put("lessonId", 999));
        // 无候选集合时不做候选限制（业务归属仍由 Service 校验）
        policy.assertReferenceAllowed(AgentToolContext.builder().teacherId(1L).build(), tool(ToolType.PREPARE), outside);
    }

    @Test
    void nestedScheduleChangesReferencesAreValidatedRecursively() throws Exception {
        AgentClarificationPolicy policy = new AgentClarificationPolicy();
        AgentToolContext ctx = AgentToolContext.builder().teacherId(1L).area(AgentArea.ADMIN)
                .activeCandidates(List.of(
                        new ClarifyCandidate("STUDENT", 10L, "张三", null),
                        new ClarifyCandidate("LESSON", 50L, "语文课", null))).build();
        JsonNode inside = objectMapper.readTree("{\"subjectId\":1,\"month\":\"2026-12\",\"changes\":["
                + "{\"type\":\"CREATE\",\"studentId\":10,\"lessonId\":50},"
                + "{\"type\":\"MOVE\",\"studentId\":10,\"lessonId\":50,\"originLessonId\":50}]}");
        policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE), inside);

        ToolCallException studentOutside = assertThrows(ToolCallException.class,
                () -> policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE),
                        objectMapper.readTree("{\"subjectId\":1,\"month\":\"2026-12\",\"changes\":["
                                + "{\"studentId\":10},{\"type\":\"CREATE\",\"studentId\":11}]}")));
        assertEquals(ToolErrorCode.CANDIDATE_NOT_ALLOWED, studentOutside.code());
        assertTrue(studentOutside.getMessage().contains("$.changes[1].studentId"), studentOutside.getMessage());

        ToolCallException lessonOutside = assertThrows(ToolCallException.class,
                () -> policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE),
                        objectMapper.readTree("{\"changes\":[{\"type\":\"MOVE\",\"lessonId\":999}]}")));
        assertEquals(ToolErrorCode.CANDIDATE_NOT_ALLOWED, lessonOutside.code());
        assertTrue(lessonOutside.getMessage().contains("$.changes[0].lessonId"), lessonOutside.getMessage());

        ToolCallException originOutside = assertThrows(ToolCallException.class,
                () -> policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE),
                        objectMapper.readTree("{\"changes\":[{\"type\":\"MAKEUP\",\"originLessonId\":51}]}")));
        assertEquals(ToolErrorCode.CANDIDATE_NOT_ALLOWED, originOutside.code());
        assertTrue(originOutside.getMessage().contains("$.changes[0].originLessonId"), originOutside.getMessage());

        // 顶层引用仍是原来的错误码与拒绝语义
        ToolCallException topLevel = assertThrows(ToolCallException.class,
                () -> policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE),
                        objectMapper.readTree("{\"studentId\":11}")));
        assertEquals(ToolErrorCode.CANDIDATE_NOT_ALLOWED, topLevel.code());

        // 首轮无候选的 PREPARE 不因嵌套引用被拒（"当候选存在时"才约束）
        policy.assertReferenceAllowed(AgentToolContext.builder().teacherId(1L).build(), tool(ToolType.PREPARE),
                objectMapper.readTree("{\"changes\":[{\"studentId\":11}]}"));
    }

    @Test
    void nestedArraysPluralKeysAndIntegralFloatsAreCovered() throws Exception {
        AgentClarificationPolicy policy = new AgentClarificationPolicy();
        AgentToolContext ctx = AgentToolContext.builder().teacherId(1L).area(AgentArea.ADMIN)
                .activeCandidates(List.of(
                        new ClarifyCandidate("STUDENT", 10L, "张三", null),
                        new ClarifyCandidate("BILL", 70L, "账单", null))).build();

        // 批量引导的数组字段、单值字段的整数数组写法：命中候选都放行
        policy.assertReferenceAllowed(ctx, tool(ToolType.GUIDE), objectMapper.readTree("{\"studentIds\":[10]}"));
        policy.assertReferenceAllowed(ctx, tool(ToolType.GUIDE), objectMapper.readTree("{\"billIds\":[70],\"studentIds\":[10]}"));
        policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE), objectMapper.readTree("{\"studentId\":[10]}"));
        policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE), objectMapper.readTree("{\"studentId\":10.0}"));
        policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE), objectMapper.readTree("{\"studentIds\":[]}"));

        ToolCallException plural = assertThrows(ToolCallException.class,
                () -> policy.assertReferenceAllowed(ctx, tool(ToolType.GUIDE),
                        objectMapper.readTree("{\"studentIds\":[10,11]}")));
        assertEquals(ToolErrorCode.CANDIDATE_NOT_ALLOWED, plural.code());
        assertTrue(plural.getMessage().contains("$.studentIds[1]"), plural.getMessage());

        ToolCallException billPlural = assertThrows(ToolCallException.class,
                () -> policy.assertReferenceAllowed(ctx, tool(ToolType.GUIDE),
                        objectMapper.readTree("{\"billIds\":[70,71]}")));
        assertEquals(ToolErrorCode.CANDIDATE_NOT_ALLOWED, billPlural.code());
        assertTrue(billPlural.getMessage().contains("$.billIds[1]"), billPlural.getMessage());

        ToolCallException deep = assertThrows(ToolCallException.class,
                () -> policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE),
                        objectMapper.readTree("{\"changes\":[[{\"studentId\":11}]]}")));
        assertEquals(ToolErrorCode.CANDIDATE_NOT_ALLOWED, deep.code());
        assertTrue(deep.getMessage().contains("$.changes[0][0].studentId"), deep.getMessage());

        // 11.0 数值上是整数：schema 的 integer 兼容写法不能绕过候选校验
        ToolCallException floatBypass = assertThrows(ToolCallException.class,
                () -> policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE),
                        objectMapper.readTree("{\"changes\":[{\"studentId\":11.0}]}")));
        assertEquals(ToolErrorCode.CANDIDATE_NOT_ALLOWED, floatBypass.code());
        assertTrue(floatBypass.getMessage().contains("$.changes[0].studentId"), floatBypass.getMessage());

        // 非整数/非数字由 schema 校验拒绝；候选策略不越权判类型，不误抛
        assertDoesNotThrow(() -> policy.assertReferenceAllowed(ctx, tool(ToolType.GUIDE),
                objectMapper.readTree("{\"studentIds\":[\"11\"]}")));
        assertDoesNotThrow(() -> policy.assertReferenceAllowed(ctx, tool(ToolType.GUIDE),
                objectMapper.readTree("{\"studentId\":null}")));
        // 该类型没有候选时不约束（只有 STUDENT/BILL 候选，LESSON 引用跳过）
        policy.assertReferenceAllowed(ctx, tool(ToolType.PREPARE), objectMapper.readTree("{\"lessonId\":999}"));
        // READ_ONLY 不做候选约束
        policy.assertReferenceAllowed(ctx, tool(ToolType.READ_ONLY),
                objectMapper.readTree("{\"changes\":[{\"studentId\":11}]}"));
    }

    @Test
    void candidateIdsAreGroupedByType() {
        AgentClarificationPolicy policy = new AgentClarificationPolicy();
        AgentToolContext ctx = AgentToolContext.builder().activeCandidates(List.of(
                new ClarifyCandidate("STUDENT", 1L, "A", null),
                new ClarifyCandidate("STUDENT", 2L, "B", null),
                new ClarifyCandidate("BILL", 3L, "C", null))).build();
        assertEquals(Set.of(1L, 2L), policy.candidateIdsByType(ctx).get("STUDENT"));
        assertEquals(Set.of(3L), policy.candidateIdsByType(ctx).get("BILL"));
        assertNull(policy.candidateIdsByType(ctx).get("LESSON"));
    }

    // ------------------------------------------------------------------ guide routes

    @Test
    void guideLinksAreWhitelistedAndCarryStableIntentQuery() {
        AgentGuideRouteRegistry routes = new AgentGuideRouteRegistry();
        Map<String, Object> link = routes.buildLink(GuideIntent.STUDENT_EDIT, Map.of("studentId", 7L));
        assertEquals("admin", link.get("targetArea"));
        assertEquals("STUDENT_EDIT", link.get("intent"));
        assertEquals("/admin/students", link.get("route"));
        assertEquals(Map.of("intent", "edit", "studentId", "7"), link.get("query"));
        assertEquals("STUDENT", link.get("objectType"));
        assertEquals(7L, link.get("objectId"));
        assertEquals(routes.defaultLabel(GuideIntent.STUDENT_EDIT), link.get("label"));

        Map<String, Object> schedule = routes.buildLink(GuideIntent.SCHEDULE_EDIT,
                Map.of("subjectId", 3L, "month", "2026-12"));
        assertEquals(Map.of("intent", "schedule", "subjectId", "3", "month", "2026-12"), schedule.get("query"));
        assertNull(schedule.get("objectType"));
        assertNull(schedule.get("objectId"));

        List<Map<String, Object>> many = routes.buildLinks(GuideIntent.BILL_MARK_PAID,
                List.of(Map.of("billId", 1L), Map.of("billId", 2L), Map.of("billId", 3L)), 2);
        assertEquals(2, many.size());
    }

    @Test
    void guideLinksRejectMissingUnknownAndMalformedParams() {
        AgentGuideRouteRegistry routes = new AgentGuideRouteRegistry();
        assertThrows(IllegalArgumentException.class, () -> routes.buildLink(GuideIntent.STUDENT_EDIT, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> routes.buildLink(GuideIntent.STUDENT_CREATE, Map.of("studentId", 1L)));
        assertThrows(IllegalArgumentException.class,
                () -> routes.buildLink(GuideIntent.STUDENT_EDIT, Map.of("studentId", "abc")));
        assertThrows(IllegalArgumentException.class,
                () -> routes.buildLink(GuideIntent.STUDENT_EDIT, Map.of("studentId", 0L)));
        assertThrows(IllegalArgumentException.class,
                () -> routes.buildLink(GuideIntent.SCHEDULE_EDIT, Map.of("month", "2026-99")));
        assertThrows(IllegalArgumentException.class, () -> routes.buildLink(null, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> routes.requireIntent("DROP_TABLE"));
    }

    @Test
    void areaAndIntentMatrixIsEnforced() {
        AgentGuideRouteRegistry routes = new AgentGuideRouteRegistry();
        assertTrue(routes.allowsRoute(AgentArea.ADMIN, "admin-students"));
        assertFalse(routes.allowsRoute(AgentArea.ADMIN, "workbench-home"));
        assertTrue(routes.allowsRoute(AgentArea.WORKBENCH, "workbench-home"));
        assertEquals(Set.of("workbench-home"), routes.routeNames(AgentArea.WORKBENCH));
        assertEquals(9, routes.allRouteNames().size());

        assertTrue(routes.allowsIntent(AgentArea.ADMIN, GuideIntent.BILL_MARK_PAID));
        assertFalse(routes.allowsIntent(AgentArea.WORKBENCH, GuideIntent.BILL_MARK_PAID));
        assertTrue(routes.allowsIntent(AgentArea.WORKBENCH, GuideIntent.LESSON_DAILY));
        assertTrue(routes.allowsSwitch(AgentArea.ADMIN, GuideIntent.LESSON_DAILY));
        assertFalse(routes.allowsSwitch(AgentArea.ADMIN, GuideIntent.STUDENT_EDIT));
        assertFalse(routes.allowsSwitch(AgentArea.WORKBENCH, GuideIntent.LESSON_DAILY));

        assertEquals(GuideIntent.LESSON_DAILY, routes.requireIntent("LESSON_DAILY"));
        assertEquals(19, GuideIntent.values().length);
    }
}
