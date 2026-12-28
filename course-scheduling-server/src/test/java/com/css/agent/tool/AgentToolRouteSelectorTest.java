package com.css.agent.tool;

import com.css.agent.config.AgentProperties;
import com.css.agent.context.AgentPageContext;
import com.css.agent.policy.AgentArea;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 确定性工具路由选择器单测（design-detail §7.1）。
 * <p>使用真实 {@link AgentToolRegistry} 与真实 {@link AgentProperties}（不启动 Spring、不连库、不调模型）；
 * 工具提供者使用轻量假 Provider，工具名/分组/类型/区域与真实 Provider 注册清单逐一核对一致。</p>
 */
class AgentToolRouteSelectorTest {

    private static final Set<AgentArea> BOTH = Set.of(AgentArea.ADMIN, AgentArea.WORKBENCH);
    private static final Set<AgentArea> ADMIN_ONLY = Set.of(AgentArea.ADMIN);
    private static final Set<AgentArea> WORKBENCH_ONLY = Set.of(AgentArea.WORKBENCH);

    private AgentProperties properties;
    private AgentToolRegistry registry;
    private AgentToolRouteSelector selector;

    @BeforeEach
    void setUp() {
        properties = new AgentProperties();
        registry = new AgentToolRegistry(List.of(fakeProvider()), new ToolSchemaValidator(), properties);
        selector = new AgentToolRouteSelector(registry, properties);
    }

    // ------------------------------------------------------------------
    // §7.1 指定用例
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("adminReadOnlyCases")
    void adminReadOnlyQueriesSelectBaseAndTopicReadToolsOnly(String message, AgentPageContext pageContext,
                                                            Set<AgentToolGroup> expectedDetected,
                                                            Set<String> expectedTopicTools) {
        AgentToolRouteDecision decision = selector.initial(AgentArea.ADMIN, pageContext, message, 1);

        assertEquals(1, decision.step());
        assertEquals(AgentToolRouteStage.INITIAL, decision.stage());
        assertEquals(AgentToolRouteMode.SELECTIVE, decision.mode());
        assertEquals(expectedDetected, selector.detectGroups(pageContext, message));
        assertEquals(selector.detectGroups(pageContext, message),
                selector.detectGroups(AgentArea.ADMIN, pageContext, message));

        List<String> actual = decision.toolNames();
        assertSubsetAndOrder(AgentArea.ADMIN, actual);
        for (String baseTool : List.of("student_search", "lesson_list", "bill_list")) {
            assertTrue(actual.contains(baseTool), "基础只读集必须始终在列: " + baseTool);
        }
        for (String expected : expectedTopicTools) {
            assertTrue(actual.contains(expected), "命中分组对应只读工具应在列: " + expected);
        }
        assertNoWriteTools(actual);

        Set<String> expectedNames = new LinkedHashSet<>(List.of("student_search", "lesson_list", "bill_list"));
        for (AgentTool tool : registry.forArea(AgentArea.ADMIN)) {
            if (!expectedNames.contains(tool.name()) && tool.type() == ToolType.READ_ONLY
                    && expectedDetected.contains(tool.group())) {
                expectedNames.add(tool.name());
            }
        }
        assertEquals(expectedNames, new LinkedHashSet<>(actual));
        assertEquals(namesOf(AgentArea.ADMIN).stream().filter(expectedNames::contains).toList(), actual);
        if (expectedDetected.isEmpty()) {
            assertEquals("BASE_ONLY", decision.reason());
        } else {
            assertTrue(decision.reason().startsWith("BASE+TOPIC:"), decision.reason());
        }
    }

    private static Stream<Arguments> adminReadOnlyCases() {
        return Stream.of(
                Arguments.of("帮我查一下小明学生档案和年级", null,
                        Set.of(AgentToolGroup.STUDENT), Set.of("student_get", "student_operation_logs")),
                Arguments.of("今天有哪些课次", null,
                        Set.of(AgentToolGroup.TEACHING), Set.of("schedule_grid", "today_lessons")),
                Arguments.of("查看本月课次汇总情况", null,
                        Set.of(AgentToolGroup.TEACHING), Set.of("monthly_lesson_summary")),
                Arguments.of("查询一下退费情况和收费单", null,
                        Set.of(AgentToolGroup.FINANCE), Set.of("bill_get", "refund_list", "finance_summary")),
                Arguments.of("本月收入多少", null,
                        Set.of(AgentToolGroup.TEACHING, AgentToolGroup.FINANCE),
                        Set.of("finance_summary", "monthly_lesson_summary")),
                Arguments.of("他有哪些课次", studentContext(1L),
                        Set.of(AgentToolGroup.STUDENT, AgentToolGroup.TEACHING),
                        Set.of("student_get", "schedule_grid")),
                Arguments.of("看看这个学生", routeContext("admin-student-list"),
                        Set.of(AgentToolGroup.STUDENT), Set.of("student_get")),
                Arguments.of("", routeContext("admin-dashboard"),
                        Set.of(AgentToolGroup.FINANCE), Set.of("finance_summary")));
    }

    @Test
    void workbenchTodayLessonsUsesWorkbenchBaseSet() {
        AgentToolRouteDecision decision = selector.initial(AgentArea.WORKBENCH, null, "今天有哪些课", 1);

        List<String> actual = decision.toolNames();
        assertSubsetAndOrder(AgentArea.WORKBENCH, actual);
        for (String baseTool : List.of("today_lessons", "workbench_overview", "lesson_list")) {
            assertTrue(actual.contains(baseTool), "工作台基础只读集必须在列: " + baseTool);
        }
        assertTrue(actual.contains("schedule_grid"));
        // STUDENT/FINANCE 未在消息或页面上命中，且不是工作台基础集，不应下发
        assertFalse(actual.contains("student_search"));
        assertFalse(actual.contains("bill_get"));
        assertNoWriteTools(actual);
        assertEquals(Set.of(AgentToolGroup.TEACHING), selector.detectGroups(null, "今天有哪些课"));
        assertTrue(decision.reason().startsWith("BASE+TOPIC:"));
    }

    @Test
    void financeKeywordsEnableFinanceGroup() {
        for (String message : List.of("查一下退费情况", "查询收费单和退费", "本月收入多少")) {
            AgentToolRouteDecision decision = selector.initial(AgentArea.ADMIN, null, message, 1);
            List<String> actual = decision.toolNames();

            assertSubsetAndOrder(AgentArea.ADMIN, actual);
            assertTrue(actual.contains("finance_summary"), "财务只读工具应在列: " + message);
            assertTrue(actual.contains("bill_get"), "财务只读工具应在列: " + message);
            assertTrue(actual.contains("refund_list"), "财务只读工具应在列: " + message);
            assertNoWriteTools(actual);
            assertFalse(actual.contains("prepare_bill_mark_paid"), "纯查询不得下发写工具: " + message);
        }
    }

    @Test
    void pageContextStudentIdWithLessonQuestionEnablesTeaching() {
        AgentPageContext context = studentContext(1L);
        String message = "他有哪些课次";

        AgentToolRouteDecision decision = selector.initial(AgentArea.ADMIN, context, message, 1);
        List<String> actual = decision.toolNames();

        assertSubsetAndOrder(AgentArea.ADMIN, actual);
        assertTrue(actual.contains("student_get"), "页面 studentId 应启用 STUDENT 只读工具");
        assertTrue(actual.contains("schedule_grid"), "课次问题应启用 TEACHING 只读工具");
        assertTrue(actual.contains("lesson_get"), "课次问题应启用 TEACHING 只读工具");
        assertNoWriteTools(actual);
        assertEquals(Set.of(AgentToolGroup.STUDENT, AgentToolGroup.TEACHING),
                selector.detectGroups(context, message));
    }

    @Test
    void writeIntentIncludesPrepareToolsOnlyForMatchedGroupAndArea() {
        // 管理后台：财务写意图仅下发 admin 的财务写工具
        AgentToolRouteDecision adminBill = selector.initial(AgentArea.ADMIN, null, "把收费单标记已收", 1);
        List<String> adminNames = adminBill.toolNames();
        assertSubsetAndOrder(AgentArea.ADMIN, adminNames);
        assertTrue(adminNames.contains("prepare_bill_mark_paid"));
        assertFalse(adminNames.contains("prepare_lesson_complete"), "不得出现 workbench 专属写工具");
        assertFalse(adminNames.contains("prepare_student_update"), "未命中 STUDENT 组不得下发学生写工具");
        for (String name : adminNames) {
            if (registry.find(name).orElseThrow().type() == ToolType.GUIDE) {
                throw new AssertionError("未命中 GUIDANCE 组不应下发引导工具: " + name);
            }
        }

        // 工作台：教学写意图下发 prepare_lesson_complete，且仅在区域白名单内
        AgentToolRouteDecision workbenchLesson = selector.initial(AgentArea.WORKBENCH, null, "把这节课记为完成", 1);
        List<String> workbenchNames = workbenchLesson.toolNames();
        assertSubsetAndOrder(AgentArea.WORKBENCH, workbenchNames);
        assertTrue(workbenchNames.contains("prepare_lesson_complete"));
        assertTrue(workbenchNames.contains("prepare_lesson_partial"));
        assertFalse(workbenchNames.contains("prepare_lesson_correct"), "仅管理员工具不得下发给工作台");
        assertFalse(workbenchNames.contains("prepare_schedule_save"), "仅管理员工具不得下发给工作台");
        assertFalse(workbenchNames.contains("prepare_bill_mark_paid"));

        // 反例：纯查询不含任何写工具
        AgentToolRouteDecision pureQuery = selector.initial(AgentArea.ADMIN, null, "查一下收费单", 1);
        assertNoWriteTools(pureQuery.toolNames());
    }

    @Test
    void ambiguousIntentConservativelyIncludesWriteTools() {
        AgentToolRouteDecision decision = selector.initial(AgentArea.ADMIN, null, "王小明课次", 1);
        List<String> actual = decision.toolNames();

        assertEquals(Set.of(AgentToolGroup.TEACHING), selector.detectGroups(null, "王小明课次"));
        assertSubsetAndOrder(AgentArea.ADMIN, actual);
        // 无查询词/写词 → POSSIBLE：仅下发命中组（TEACHING）的写工具
        assertTrue(actual.contains("prepare_schedule_save"));
        assertTrue(actual.contains("prepare_slot_create"));
        assertFalse(actual.contains("prepare_student_update"));
        assertFalse(actual.contains("prepare_student_create"));
        assertFalse(actual.contains("prepare_bill_mark_paid"));
        assertFalse(actual.contains("guide_switch_area"));
    }

    @Test
    void fullModeReturnsExactlyForAreaToolSet() {
        for (AgentArea area : List.of(AgentArea.ADMIN, AgentArea.WORKBENCH)) {
            AgentToolRouteDecision decision = selector.full(area, 3);
            List<String> expectedNames = namesOf(area);
            assertEquals(expectedNames, decision.toolNames());
            assertEquals(3, decision.step());
            assertEquals(AgentToolRouteStage.FULL, decision.stage());
            assertEquals(AgentToolRouteMode.FULL, decision.mode());
            assertEquals("MODE_FULL", decision.reason());
            Set<AgentToolGroup> expectedGroups = new LinkedHashSet<>(
                    expectedNames.stream().map(n -> registry.find(n).orElseThrow().group()).toList());
            assertEquals(expectedGroups, decision.groups());
        }

        // properties 配置 FULL 时 initial 直接返回 full 决策
        properties.setToolRoutingMode(AgentToolRouteMode.FULL);
        AgentToolRouteDecision initial = selector.initial(AgentArea.ADMIN, null, "查一下学生档案", 1);
        AgentToolRouteDecision full = selector.full(AgentArea.ADMIN, 1);
        assertEquals(full.toolNames(), initial.toolNames());
        assertEquals(AgentToolRouteStage.FULL, initial.stage());
        assertEquals(AgentToolRouteMode.FULL, initial.mode());
        assertEquals("MODE_FULL", initial.reason());
    }

    @Test
    void expansionAfterTextDenialAddsMissingGroupUpToMax() {
        String userMessage = "查一下学生档案";
        AgentToolRouteDecision initial = selector.initial(AgentArea.ADMIN, null, userMessage, 1);
        assertTrue(initial.toolNames().contains("student_get"));
        assertFalse(initial.toolNames().contains("bill_get"));

        // 无拒答线索 → 不补发
        assertTrue(selector.expandAfterText(initial, 2, 0, AgentArea.ADMIN, null, userMessage,
                "收费单汇总如下。").isEmpty());
        // 拒答线索但未带来未覆盖新组 → 不补发
        assertTrue(selector.expandAfterText(initial, 2, 0, AgentArea.ADMIN, null, userMessage,
                "抱歉，暂时无法查看。").isEmpty());

        // 第 1 次补发：拒答 + 收费单 → FINANCE 只读工具（写意图 NONE）
        Optional<AgentToolRouteDecision> exp1Opt = selector.expandAfterText(initial, 2, 0, AgentArea.ADMIN,
                null, userMessage, "抱歉，我无法查询收费单信息。");
        assertTrue(exp1Opt.isPresent());
        AgentToolRouteDecision exp1 = exp1Opt.get();
        assertEquals(2, exp1.step());
        assertEquals(AgentToolRouteStage.EXPANSION_1, exp1.stage());
        assertEquals(AgentToolRouteMode.SELECTIVE, exp1.mode());
        assertEquals("EXPANSION_TEXT:FINANCE", exp1.reason());
        assertSubsetAndOrder(AgentArea.ADMIN, exp1.toolNames());
        assertTrue(exp1.toolNames().containsAll(initial.toolNames()));
        assertTrue(exp1.toolNames().contains("bill_get"));
        assertTrue(exp1.toolNames().contains("finance_summary"));
        assertNoWriteTools(exp1.toolNames());

        // 第 2 次补发：拒答 + 课次 → TEACHING 只读工具
        Optional<AgentToolRouteDecision> exp2Opt = selector.expandAfterText(exp1, 3, 1, AgentArea.ADMIN,
                null, userMessage, "抱歉，我无法查询课次信息。");
        assertTrue(exp2Opt.isPresent());
        AgentToolRouteDecision exp2 = exp2Opt.get();
        assertEquals(3, exp2.step());
        assertEquals(AgentToolRouteStage.EXPANSION_2, exp2.stage());
        assertEquals("EXPANSION_TEXT:TEACHING", exp2.reason());
        assertSubsetAndOrder(AgentArea.ADMIN, exp2.toolNames());
        assertTrue(exp2.toolNames().containsAll(exp1.toolNames()));
        assertTrue(exp2.toolNames().contains("schedule_grid"));

        // 第 3 次（超上限）→ empty
        assertTrue(selector.expandAfterText(exp2, 4, 2, AgentArea.ADMIN, null, userMessage,
                "无法查询学生信息").isEmpty());

        // 配置上限为 1 时，已用 1 次即不再补发
        properties.setToolRouteMaxExpansions(1);
        assertTrue(selector.expandAfterText(initial, 2, 1, AgentArea.ADMIN, null, userMessage,
                "无法查询收费单").isEmpty());
    }

    @Test
    void expansionAfterReadResultDomainKeysAddsSingleTargetGroup() {
        String userMessage = "查一下学生档案";
        AgentToolRouteDecision studentInitial = selector.initial(AgentArea.ADMIN, null, userMessage, 1);

        // 顶层 billId/unpaidBills → 补 FINANCE 只读工具（写意图 NONE）
        ObjectNode billData = JsonNodeFactory.instance.objectNode();
        billData.put("billId", 101);
        billData.set("unpaidBills", JsonNodeFactory.instance.arrayNode());
        Optional<AgentToolRouteDecision> financeOpt = selector.expandAfterReadResults(studentInitial, 2, 0,
                AgentArea.ADMIN, null, userMessage, List.of(ToolOutcome.success(billData)));
        assertTrue(financeOpt.isPresent());
        AgentToolRouteDecision financeExp = financeOpt.get();
        assertEquals(2, financeExp.step());
        assertEquals(AgentToolRouteStage.EXPANSION_1, financeExp.stage());
        assertEquals("EXPANSION_READ_KEYS:FINANCE", financeExp.reason());
        assertSubsetAndOrder(AgentArea.ADMIN, financeExp.toolNames());
        assertTrue(financeExp.toolNames().containsAll(studentInitial.toolNames()));
        assertTrue(financeExp.toolNames().contains("bill_get"));
        assertTrue(financeExp.toolNames().contains("refund_list"));
        assertTrue(financeExp.toolNames().contains("finance_summary"));
        assertNoWriteTools(financeExp.toolNames());

        // 多个未覆盖域按优先级只补一组：学生已覆盖时 TEACHING 优先于 FINANCE
        ObjectNode multi = JsonNodeFactory.instance.objectNode();
        multi.put("studentId", 5);
        multi.put("lessonId", 7);
        multi.put("billId", 9);
        Optional<AgentToolRouteDecision> teachingOpt = selector.expandAfterReadResults(studentInitial, 2, 0,
                AgentArea.ADMIN, null, userMessage, List.of(ToolOutcome.success(multi)));
        assertTrue(teachingOpt.isPresent());
        assertEquals("EXPANSION_READ_KEYS:TEACHING", teachingOpt.get().reason());
        assertTrue(teachingOpt.get().toolNames().contains("lesson_get"));
        assertFalse(teachingOpt.get().toolNames().contains("bill_get"), "一次补发只扩一个目标组");

        // 学生未覆盖时 STUDENT 优先级高于 TEACHING/FINANCE
        AgentToolRouteDecision financeInitial = selector.initial(AgentArea.ADMIN, null, "查一下收费单", 1);
        Optional<AgentToolRouteDecision> studentOpt = selector.expandAfterReadResults(financeInitial, 2, 0,
                AgentArea.ADMIN, null, "查一下收费单", List.of(ToolOutcome.success(multi)));
        assertTrue(studentOpt.isPresent());
        assertEquals("EXPANSION_READ_KEYS:STUDENT", studentOpt.get().reason());
        assertTrue(studentOpt.get().toolNames().contains("student_get"));
        assertFalse(studentOpt.get().toolNames().contains("lesson_get"));

        // 未新增工具 / 失败结果 / data 为空 → 不补发
        ObjectNode covered = JsonNodeFactory.instance.objectNode();
        covered.put("studentName", "小明");
        assertTrue(selector.expandAfterReadResults(studentInitial, 2, 0, AgentArea.ADMIN, null, userMessage,
                List.of(ToolOutcome.success(covered))).isEmpty());
        ToolOutcome failed = new ToolOutcome(false, billData, null, false, null, null, false,
                Set.of(), List.of(), null);
        assertTrue(selector.expandAfterReadResults(studentInitial, 2, 0, AgentArea.ADMIN, null, userMessage,
                List.of(failed)).isEmpty());
        assertTrue(selector.expandAfterReadResults(studentInitial, 2, 0, AgentArea.ADMIN, null, userMessage,
                List.of(ToolOutcome.success(null))).isEmpty());

        // 顶层数组只取前 3 个元素字段
        ArrayNode tailOnly = JsonNodeFactory.instance.arrayNode();
        for (int i = 0; i < 3; i++) {
            tailOnly.addObject().put("x", i);
        }
        tailOnly.addObject().put("billId", 99);
        assertTrue(selector.expandAfterReadResults(studentInitial, 2, 0, AgentArea.ADMIN, null, userMessage,
                List.of(ToolOutcome.success(tailOnly))).isEmpty());
        ArrayNode head = JsonNodeFactory.instance.arrayNode();
        head.addObject().put("billId", 99);
        assertTrue(selector.expandAfterReadResults(studentInitial, 2, 0, AgentArea.ADMIN, null, userMessage,
                List.of(ToolOutcome.success(head))).isPresent());
    }

    @Test
    void expansionNeverBypassesAreaOrStepBudget() {
        String wbMessage = "今天有哪些课";
        AgentToolRouteDecision wbInitial = selector.initial(AgentArea.WORKBENCH, null, wbMessage, 1);
        ObjectNode billData = JsonNodeFactory.instance.objectNode();
        billData.put("billId", 1);

        // 结果键只在 forArea 内取工具：工作台不出现仅管理员可用的财务写工具
        Optional<AgentToolRouteDecision> wbExpOpt = selector.expandAfterReadResults(wbInitial, 2, 0,
                AgentArea.WORKBENCH, null, wbMessage, List.of(ToolOutcome.success(billData)));
        assertTrue(wbExpOpt.isPresent());
        AgentToolRouteDecision wbExp = wbExpOpt.get();
        assertEquals("EXPANSION_READ_KEYS:FINANCE", wbExp.reason());
        assertSubsetAndOrder(AgentArea.WORKBENCH, wbExp.toolNames());
        assertTrue(namesOf(AgentArea.WORKBENCH).containsAll(wbExp.toolNames()));
        assertFalse(wbExp.toolNames().contains("prepare_bill_mark_paid"));
        assertTrue(wbExp.toolNames().contains("bill_get"));

        // 步数预算：nextStep 超过 maxSteps（或非正）不补发
        int overStep = properties.getMaxSteps() + 1;
        assertTrue(selector.expandAfterReadResults(wbInitial, overStep, 0, AgentArea.WORKBENCH, null,
                wbMessage, List.of(ToolOutcome.success(billData))).isEmpty());
        assertTrue(selector.expandAfterText(wbInitial, overStep, 0, AgentArea.WORKBENCH, null, wbMessage,
                "无法查询账单").isEmpty());
        assertTrue(selector.expandAfterText(wbInitial, 0, 0, AgentArea.WORKBENCH, null, wbMessage,
                "无法查询账单").isEmpty());

        // 配置上限：0 关闭补发；1 时已用 1 次不再补发
        properties.setToolRouteMaxExpansions(0);
        assertTrue(selector.expandAfterReadResults(wbInitial, 2, 0, AgentArea.WORKBENCH, null, wbMessage,
                List.of(ToolOutcome.success(billData))).isEmpty());
        properties.setToolRouteMaxExpansions(1);
        assertTrue(selector.expandAfterReadResults(wbInitial, 2, 1, AgentArea.WORKBENCH, null, wbMessage,
                List.of(ToolOutcome.success(billData))).isEmpty());
        assertTrue(selector.expandAfterText(wbInitial, 2, 1, AgentArea.WORKBENCH, null, wbMessage,
                "无法查询账单").isEmpty());
        Optional<AgentToolRouteDecision> oneLeft = selector.expandAfterReadResults(wbInitial, 2, 0,
                AgentArea.WORKBENCH, null, wbMessage, List.of(ToolOutcome.success(billData)));
        assertTrue(oneLeft.isPresent());
        assertEquals(AgentToolRouteStage.EXPANSION_1, oneLeft.get().stage());

        // full 模式决策不触发补发
        AgentToolRouteDecision fullDecision = selector.full(AgentArea.WORKBENCH, 1);
        assertTrue(selector.expandAfterReadResults(fullDecision, 2, 0, AgentArea.WORKBENCH, null,
                wbMessage, List.of(ToolOutcome.success(billData))).isEmpty());
        assertTrue(selector.expandAfterText(fullDecision, 2, 0, AgentArea.WORKBENCH, null, wbMessage,
                "无法查询账单").isEmpty());
    }

    @Test
    void referenceCuePatternMatchesOnlyExplicitReference() {
        for (String hit : List.of("第一个", "第二位", "第3条", "第四节", "第 2 张", "第一名",
                "上面那个", "前面的", "刚才提的", "前者", "后者", "其中第2个", "选那个", "选那位")) {
            assertTrue(AgentToolRouteSelector.hasReferenceCue(hit), "应命中指代词: " + hit);
        }
        for (String miss : List.of("这个月", "今天", "本月排课", "本月排课统计", "查一下学生档案", "", "第")) {
            assertFalse(AgentToolRouteSelector.hasReferenceCue(miss), "不应命中指代词: " + miss);
        }
        assertFalse(AgentToolRouteSelector.hasReferenceCue(null));
    }

    // ------------------------------------------------------------------
    // 补充用例：explainOnly 与决策防御性拷贝
    // ------------------------------------------------------------------

    @Test
    void explainOnlyReturnsEmptyToolsAndWriteLockedReason() {
        AgentToolRouteDecision selective = selector.explainOnly(4);
        assertEquals(4, selective.step());
        assertEquals(AgentToolRouteStage.EXPLAIN_ONLY, selective.stage());
        assertEquals(AgentToolRouteMode.SELECTIVE, selective.mode());
        assertTrue(selective.toolNames().isEmpty());
        assertTrue(selective.groups().isEmpty());
        assertEquals("WRITE_LOCKED", selective.reason());

        properties.setToolRoutingMode(AgentToolRouteMode.FULL);
        AgentToolRouteDecision full = selector.explainOnly(5);
        assertEquals(AgentToolRouteMode.FULL, full.mode());
        assertEquals(AgentToolRouteStage.EXPLAIN_ONLY, full.stage());
        assertEquals("WRITE_LOCKED", full.reason());
        assertTrue(full.toolNames().isEmpty());
    }

    @Test
    void decisionDefensivelyCopiesGroupsAndToolNames() {
        Set<AgentToolGroup> groups = new LinkedHashSet<>(List.of(AgentToolGroup.STUDENT, AgentToolGroup.FINANCE));
        List<String> toolNames = new ArrayList<>(List.of("bill_list", "student_search"));
        AgentToolRouteDecision decision = new AgentToolRouteDecision(1, AgentToolRouteStage.INITIAL,
                AgentToolRouteMode.SELECTIVE, groups, toolNames, "BASE_ONLY");

        groups.clear();
        toolNames.clear();

        assertEquals(List.of(AgentToolGroup.STUDENT, AgentToolGroup.FINANCE), new ArrayList<>(decision.groups()));
        assertEquals(List.of("bill_list", "student_search"), decision.toolNames());
    }

    // ------------------------------------------------------------------
    // 辅助：断言与数据构造
    // ------------------------------------------------------------------

    private List<String> namesOf(AgentArea area) {
        return registry.forArea(area).stream().map(AgentTool::name).toList();
    }

    private void assertSubsetAndOrder(AgentArea area, List<String> actual) {
        List<String> areaNames = namesOf(area);
        assertTrue(areaNames.containsAll(actual), "下发工具必须属于区域白名单: " + actual);
        assertEquals(actual.size(), new LinkedHashSet<>(actual).size(), "工具名不得重复");
        List<String> expectedOrder = areaNames.stream().filter(actual::contains).toList();
        assertEquals(expectedOrder, actual, "工具顺序必须等于 forArea 过滤序");
    }

    private void assertNoWriteTools(List<String> toolNames) {
        for (String name : toolNames) {
            AgentTool tool = registry.find(name).orElseThrow();
            assertEquals(ToolType.READ_ONLY, tool.type(), "纯查询不得下发写/引导工具: " + name);
        }
    }

    private static AgentPageContext studentContext(long studentId) {
        AgentPageContext context = new AgentPageContext();
        context.setStudentId(studentId);
        return context;
    }

    private static AgentPageContext routeContext(String routeName) {
        AgentPageContext context = new AgentPageContext();
        context.setRouteName(routeName);
        return context;
    }

    // ------------------------------------------------------------------
    // 轻量假 Provider：工具清单与真实 Provider 注册定义保持一致
    // ------------------------------------------------------------------

    private static AgentToolProvider fakeProvider() {
        return () -> {
            List<AgentTool> tools = new ArrayList<>();

            // 学生只读（StudentReadToolProvider，STUDENT / READ_ONLY / 双区域）
            tools.add(read("student_search", AgentToolGroup.STUDENT));
            tools.add(read("student_get", AgentToolGroup.STUDENT));
            tools.add(read("student_contact_get", AgentToolGroup.STUDENT));
            tools.add(read("student_remark_get", AgentToolGroup.STUDENT));
            tools.add(read("student_courses", AgentToolGroup.STUDENT));
            tools.add(read("student_prices", AgentToolGroup.STUDENT));
            tools.add(read("student_lesson_summary", AgentToolGroup.STUDENT));
            tools.add(read("student_operation_logs", AgentToolGroup.STUDENT));

            // 教学只读（TeachingReadToolProvider，TEACHING / READ_ONLY / 双区域）
            tools.add(read("slot_list", AgentToolGroup.TEACHING));
            tools.add(read("schedule_grid", AgentToolGroup.TEACHING));
            tools.add(read("schedule_free_slots", AgentToolGroup.TEACHING));
            tools.add(read("lesson_list", AgentToolGroup.TEACHING));
            tools.add(read("lesson_get", AgentToolGroup.TEACHING));
            tools.add(read("lesson_note_get", AgentToolGroup.TEACHING));
            tools.add(read("lesson_operation_logs", AgentToolGroup.TEACHING));
            tools.add(read("today_lessons", AgentToolGroup.TEACHING));
            tools.add(read("monthly_lesson_summary", AgentToolGroup.TEACHING));
            tools.add(read("missed_lessons", AgentToolGroup.TEACHING));
            tools.add(read("deferred_pending_lessons", AgentToolGroup.TEACHING));

            // 财务只读（FinanceReadToolProvider，FINANCE / READ_ONLY / 双区域；含 workbench_overview）
            tools.add(read("bill_list", AgentToolGroup.FINANCE));
            tools.add(read("bill_get", AgentToolGroup.FINANCE));
            tools.add(read("refund_list", AgentToolGroup.FINANCE));
            tools.add(read("refund_get", AgentToolGroup.FINANCE));
            tools.add(read("refund_pending_list", AgentToolGroup.FINANCE));
            tools.add(read("finance_summary", AgentToolGroup.FINANCE));
            tools.add(read("workbench_overview", AgentToolGroup.FINANCE));

            // 写准备工具（PrepareActionToolProvider，PREPARE）
            tools.add(prepare("prepare_student_create", AgentToolGroup.STUDENT, ADMIN_ONLY));
            tools.add(prepare("prepare_student_update", AgentToolGroup.STUDENT, ADMIN_ONLY));
            tools.add(prepare("prepare_slot_create", AgentToolGroup.TEACHING, ADMIN_ONLY));
            tools.add(prepare("prepare_slot_update", AgentToolGroup.TEACHING, ADMIN_ONLY));
            tools.add(prepare("prepare_slot_delete", AgentToolGroup.TEACHING, ADMIN_ONLY));
            tools.add(prepare("prepare_slot_sort", AgentToolGroup.TEACHING, ADMIN_ONLY));
            tools.add(prepare("prepare_schedule_save", AgentToolGroup.TEACHING, ADMIN_ONLY));
            tools.add(prepare("prepare_lesson_complete", AgentToolGroup.TEACHING, WORKBENCH_ONLY));
            tools.add(prepare("prepare_lesson_partial", AgentToolGroup.TEACHING, WORKBENCH_ONLY));
            tools.add(prepare("prepare_lesson_leave", AgentToolGroup.TEACHING, WORKBENCH_ONLY));
            tools.add(prepare("prepare_lesson_correct", AgentToolGroup.TEACHING, ADMIN_ONLY));
            tools.add(prepare("prepare_lesson_note_create", AgentToolGroup.TEACHING, BOTH));
            tools.add(prepare("prepare_lesson_note_update", AgentToolGroup.TEACHING, BOTH));
            tools.add(prepare("prepare_bill_mark_paid", AgentToolGroup.FINANCE, ADMIN_ONLY));

            // 引导工具（GuideActionToolProvider，GUIDANCE / GUIDE）
            tools.add(guide("guide_switch_area", BOTH));
            tools.add(guide("guide_student_price_update", ADMIN_ONLY));
            tools.add(guide("guide_student_pause", ADMIN_ONLY));
            tools.add(guide("guide_student_resume", ADMIN_ONLY));
            tools.add(guide("guide_student_close", ADMIN_ONLY));
            tools.add(guide("guide_student_withdraw", ADMIN_ONLY));
            tools.add(guide("guide_student_reopen", ADMIN_ONLY));
            tools.add(guide("guide_bill_revoke_paid", ADMIN_ONLY));
            tools.add(guide("guide_refund_mark_refunded", ADMIN_ONLY));
            tools.add(guide("guide_refund_pending_mark_transferred", ADMIN_ONLY));
            tools.add(guide("guide_batch_finance", ADMIN_ONLY));
            tools.add(guide("guide_batch_student_status", ADMIN_ONLY));

            return tools;
        };
    }

    private static AgentTool read(String name, AgentToolGroup group) {
        return tool(name, group, ToolType.READ_ONLY, BOTH);
    }

    private static AgentTool prepare(String name, AgentToolGroup group, Set<AgentArea> areas) {
        return tool(name, group, ToolType.PREPARE, areas);
    }

    private static AgentTool guide(String name, Set<AgentArea> areas) {
        return tool(name, AgentToolGroup.GUIDANCE, ToolType.GUIDE, areas);
    }

    private static AgentTool tool(String name, AgentToolGroup group, ToolType type, Set<AgentArea> areas) {
        return new AgentTool(name, "标题-" + name, "说明", group, type, areas, AgentToolSchemas.emptySchema(),
                (ctx, args) -> ToolOutcome.success(JsonNodeFactory.instance.objectNode()));
    }
}
