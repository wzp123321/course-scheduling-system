package com.css.agent.tool;

import com.css.agent.config.AgentProperties;
import com.css.agent.context.AgentPageContext;
import com.css.agent.policy.AgentArea;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 确定性工具路由选择器（design-detail §4、§9 D4–D9/D14）。
 * <p>只读 {@link AgentToolRegistry} 与入参，不访问数据库、不调用模型、不修改注册表；
 * 所有判定均为固定词表/规则，输出顺序固定为 {@code forArea(area)} 的名称序。</p>
 * <p>规则层次：基础只读集（恒下发）→ 分组扩展（关键词 + 页面线索）→ 写意图三态门控
 * （EXPLICIT/POSSIBLE/NONE，仅决定 PREPARE/GUIDE 是否下发）→ 二阶段补发（文本拒答/只读结果域键）。</p>
 */
@Component
public class AgentToolRouteSelector {

    /** 基础只读工具（design-detail §4.2 第 1 层、§9 D5）；仅当区域工具集中确实存在时生效。 */
    private static final Map<AgentArea, List<String>> BASE_TOOLS = Map.of(
            AgentArea.ADMIN, List.of("student_search", "lesson_list", "bill_list"),
            AgentArea.WORKBENCH, List.of("today_lessons", "workbench_overview", "lesson_list"));

    /** 分组固定优先级：文本补发原因码分组顺序与只读结果补发单一目标组选择顺序。 */
    private static final List<AgentToolGroup> GROUP_PRIORITY = List.of(
            AgentToolGroup.STUDENT, AgentToolGroup.TEACHING, AgentToolGroup.FINANCE,
            AgentToolGroup.WORKBENCH, AgentToolGroup.GUIDANCE);

    /** 只读结果域键命中后的目标组优先级（§4.4 触发 B：一次补发只扩一组）。 */
    private static final List<AgentToolGroup> READ_KEY_PRIORITY = List.of(
            AgentToolGroup.STUDENT, AgentToolGroup.TEACHING, AgentToolGroup.FINANCE,
            AgentToolGroup.WORKBENCH);

    /** 拒答/能力不足固定短语集合（§4.4 触发 A）。 */
    private static final List<String> DENIAL_PHRASES = List.of(
            "无法查询", "无法获取", "无法查看", "无法办理", "无法完成", "无法执行",
            "不支持", "暂不支持", "没有权限", "没有相关工具", "做不到", "不能查询", "不能办理");

    /** 只读查询词（写意图 NONE 判定用，§4.2 第 3 层）。 */
    private static final List<String> QUERY_WORDS = List.of(
            "查", "查询", "看", "看一下", "查看", "列出", "列一下", "有哪些", "多少", "几节",
            "汇总", "统计", "解释", "说明", "是什么", "哪些", "情况", "明细", "列表", "概览",
            "多少元", "收入多少");

    /** 通用写动作词（每组成员共用）。{@code 记} 在匹配时按“记(?!录)”处理，避免“课后记录”等误命中。 */
    private static final List<String> COMMON_WRITE_WORDS = List.of(
            "登记", "记", "标记", "标为", "改为", "修改", "更新", "新增", "新建", "创建",
            "删除", "删掉", "保存", "提交", "调整", "重排", "排序", "退回", "退掉", "加上", "去掉");

    private static final Pattern JI_NOT_RECORD = Pattern.compile("记(?!录)");

    /** 否定前缀片段（如“不要修改任何内容”），仅在写动作词匹配前的副本中剔除，避免否定句被当成写意图。 */
    private static final Pattern NEGATION_CLAUSE = Pattern.compile(
            "(?:不要|不用|不需要|无需|禁止|请勿|切勿)[^，,。.；;！!？?\\n]{0,12}");

    /** 指代词正则（§5.3 第 6 步 / D14）：仅命中明确选择/顺承引用，不命中“这个月/今天/本月排课”。 */
    private static final Pattern REFERENCE_CUE = Pattern.compile(
            "第\\s*[一二三四五六七八九十两0-9]+\\s*(?:个|位|条|节|张|名)?"
                    + "|(?:上面|前面|刚才)(?:那|的|提)"
                    + "|前者|后者|其中(?:的)?第"
                    + "|选那[个位]");

    private static final Map<AgentToolGroup, List<String>> GROUP_KEYWORDS = buildGroupKeywords();
    private static final Map<AgentToolGroup, List<String>> WRITE_WORDS = buildWriteWords();
    private static final Map<AgentToolGroup, Set<String>> READ_RESULT_KEYS = buildReadResultKeys();

    private final AgentToolRegistry toolRegistry;
    private final AgentProperties properties;

    public AgentToolRouteSelector(AgentToolRegistry toolRegistry, AgentProperties properties) {
        this.toolRegistry = toolRegistry;
        this.properties = properties;
    }

    /**
     * 仅基于消息关键词与页面上下文线索的分组判定（不含基础只读保底组），供澄清话题判定与选择器内部复用。
     */
    public Set<AgentToolGroup> detectGroups(AgentPageContext pageContext, String message) {
        String text = normalizeMessage(message);
        String route = routeNameOf(pageContext);
        Set<AgentToolGroup> groups = new LinkedHashSet<>();
        if (containsAny(text, GROUP_KEYWORDS.get(AgentToolGroup.STUDENT)) || studentClue(pageContext, route)) {
            groups.add(AgentToolGroup.STUDENT);
        }
        if (containsAny(text, GROUP_KEYWORDS.get(AgentToolGroup.TEACHING)) || teachingClue(pageContext, route)) {
            groups.add(AgentToolGroup.TEACHING);
        }
        if (containsAny(text, GROUP_KEYWORDS.get(AgentToolGroup.FINANCE)) || financeClue(pageContext, route)) {
            groups.add(AgentToolGroup.FINANCE);
        }
        if (containsAny(text, GROUP_KEYWORDS.get(AgentToolGroup.WORKBENCH)) || route.startsWith("workbench")) {
            groups.add(AgentToolGroup.WORKBENCH);
        }
        if (containsAny(text, GROUP_KEYWORDS.get(AgentToolGroup.GUIDANCE))) {
            groups.add(AgentToolGroup.GUIDANCE);
        }
        return groups;
    }

    /**
     * 区域重载：规则与 {@link #detectGroups(AgentPageContext, String)} 一致（分组判定不按区域裁剪；
     * 实际取工具始终限定在 {@code forArea(area)} 内）。
     */
    public Set<AgentToolGroup> detectGroups(AgentArea area, AgentPageContext pageContext, String message) {
        // area 仅保留语义入口，判定不依赖区域；取工具时再由 forArea(area) 做白名单过滤
        return detectGroups(pageContext, message);
    }

    /**
     * 首轮决策：full 模式直接返回全量；否则基础只读集 + 分组只读工具 + 写意图门控的 PREPARE/GUIDE。
     */
    public AgentToolRouteDecision initial(AgentArea area, AgentPageContext pageContext, String userMessage, int step) {
        if (properties.getToolRoutingMode() == AgentToolRouteMode.FULL) {
            return full(area, step);
        }
        String message = normalizeMessage(userMessage);
        List<AgentTool> areaTools = toolRegistry.forArea(area);
        Set<AgentToolGroup> detected = detectGroups(area, pageContext, message);
        List<AgentTool> selected = selectInitialTools(area, areaTools, detected, message);
        List<String> toolNames = selected.stream().map(AgentTool::name).toList();
        Set<AgentToolGroup> groups = sortedGroupsOfNames(toolNames);
        Set<AgentToolGroup> topicGroups = EnumSet.noneOf(AgentToolGroup.class);
        for (AgentTool tool : selected) {
            if (!isBaseTool(area, tool) && tool.group() != null) {
                topicGroups.add(tool.group());
            }
        }
        String reason = topicGroups.isEmpty()
                ? "BASE_ONLY"
                : "BASE+TOPIC:" + joinGroupsByPriority(topicGroups);
        return new AgentToolRouteDecision(step, AgentToolRouteStage.INITIAL, AgentToolRouteMode.SELECTIVE,
                groups, toolNames, reason);
    }

    /**
     * 触发 A：模型未调用工具且有文本（拒答/能力不足线索）+ 新组关键词时的补发。
     * <p>目标 = 当前工具 ∪ initial(area, ctx, userMessage + " " + assistantText)，必须实际新增至少 1 个工具。</p>
     */
    public Optional<AgentToolRouteDecision> expandAfterText(AgentToolRouteDecision current, int nextStep,
                                                            int expansionsUsed, AgentArea area,
                                                            AgentPageContext pageContext, String userMessage,
                                                            String assistantText) {
        if (current == null || isFullDecision(current) || !canExpand(nextStep, expansionsUsed)) {
            return Optional.empty();
        }
        if (assistantText == null || assistantText.isBlank()) {
            return Optional.empty();
        }
        if (!containsAny(assistantText.toLowerCase(Locale.ROOT), DENIAL_PHRASES)) {
            return Optional.empty();
        }
        String combined = normalizeMessage(userMessage) + " " + assistantText;
        Set<AgentToolGroup> detected = detectGroups(area, pageContext, combined);
        boolean hasUncovered = false;
        for (AgentToolGroup group : detected) {
            if (!isGroupCovered(current, area, group)) {
                hasUncovered = true;
                break;
            }
        }
        if (!hasUncovered) {
            return Optional.empty();
        }
        AgentToolRouteDecision expandedInitial = initial(area, pageContext, combined, nextStep);
        List<String> merged = mergeNames(area, current.toolNames(), expandedInitial.toolNames());
        List<String> added = addedNames(current.toolNames(), merged);
        if (added.isEmpty()) {
            return Optional.empty();
        }
        Set<AgentToolGroup> addedGroups = EnumSet.noneOf(AgentToolGroup.class);
        for (String name : added) {
            toolRegistry.find(name).map(AgentTool::group).ifPresent(addedGroups::add);
        }
        AgentToolGroup reasonGroup = firstByPriority(addedGroups);
        AgentToolRouteStage stage = expansionStage(expansionsUsed);
        if (reasonGroup == null || stage == null) {
            return Optional.empty();
        }
        return Optional.of(new AgentToolRouteDecision(nextStep, stage, current.mode(),
                sortedGroupsOfNames(merged), merged, "EXPANSION_TEXT:" + reasonGroup.name()));
    }

    /**
     * 触发 B：本轮只读工具结果顶层域键命中未覆盖分组时的补发。
     * <p>忽略 {@code !ok()} 或 {@code data()==null} 的结果；按 STUDENT→TEACHING→FINANCE→WORKBENCH
     * 固定优先级只扩一个未覆盖组；写工具仅在目标组写意图非 NONE 时按 §4.2 第 3 层下发。</p>
     */
    public Optional<AgentToolRouteDecision> expandAfterReadResults(AgentToolRouteDecision current, int nextStep,
                                                                   int expansionsUsed, AgentArea area,
                                                                   AgentPageContext pageContext, String userMessage,
                                                                   List<ToolOutcome> readOutcomes) {
        if (current == null || isFullDecision(current) || !canExpand(nextStep, expansionsUsed)) {
            return Optional.empty();
        }
        if (readOutcomes == null || readOutcomes.isEmpty()) {
            return Optional.empty();
        }
        List<AgentTool> areaTools = toolRegistry.forArea(area);
        if (areaTools.isEmpty()) {
            return Optional.empty();
        }
        Set<AgentToolGroup> hitGroups = EnumSet.noneOf(AgentToolGroup.class);
        for (ToolOutcome outcome : readOutcomes) {
            if (outcome == null || !outcome.ok() || outcome.data() == null) {
                continue;
            }
            Set<String> fieldNames = new LinkedHashSet<>();
            collectFieldNames(outcome.data(), fieldNames);
            if (fieldNames.isEmpty()) {
                continue;
            }
            for (Map.Entry<AgentToolGroup, Set<String>> entry : READ_RESULT_KEYS.entrySet()) {
                for (String field : fieldNames) {
                    if (entry.getValue().contains(field)) {
                        hitGroups.add(entry.getKey());
                        break;
                    }
                }
            }
        }
        if (hitGroups.isEmpty()) {
            return Optional.empty();
        }
        AgentToolGroup target = null;
        for (AgentToolGroup group : READ_KEY_PRIORITY) {
            if (hitGroups.contains(group) && !isGroupCovered(current, area, group)
                    && areaHasGroup(areaTools, group)) {
                target = group;
                break;
            }
        }
        if (target == null) {
            return Optional.empty();
        }
        WriteIntent intent = writeIntent(target, normalizeMessage(userMessage));
        List<String> groupNames = new ArrayList<>();
        for (AgentTool tool : areaTools) {
            if (tool.group() != target) {
                continue;
            }
            if (tool.type() == ToolType.READ_ONLY) {
                groupNames.add(tool.name());
            } else if ((tool.type() == ToolType.PREPARE || tool.type() == ToolType.GUIDE)
                    && intent != WriteIntent.NONE) {
                groupNames.add(tool.name());
            }
        }
        List<String> merged = mergeNames(area, current.toolNames(), groupNames);
        if (addedNames(current.toolNames(), merged).isEmpty()) {
            return Optional.empty();
        }
        AgentToolRouteStage stage = expansionStage(expansionsUsed);
        if (stage == null) {
            return Optional.empty();
        }
        return Optional.of(new AgentToolRouteDecision(nextStep, stage, current.mode(),
                sortedGroupsOfNames(merged), merged, "EXPANSION_READ_KEYS:" + target.name()));
    }

    /** full 模式决策：返回 forArea 全量工具（名称序）、出现过的全部分组、stage=FULL、reason=MODE_FULL。 */
    public AgentToolRouteDecision full(AgentArea area, int step) {
        List<AgentTool> tools = toolRegistry.forArea(area);
        List<String> toolNames = tools.stream().map(AgentTool::name).toList();
        Set<AgentToolGroup> groups = sortedGroupsOfNames(toolNames);
        return new AgentToolRouteDecision(step, AgentToolRouteStage.FULL, AgentToolRouteMode.FULL,
                groups, toolNames, "MODE_FULL");
    }

    /** 写锁定后的解释调用：空工具、stage=EXPLAIN_ONLY、reason=WRITE_LOCKED；mode 反映当前配置模式。 */
    public AgentToolRouteDecision explainOnly(int step) {
        AgentToolRouteMode mode = properties.getToolRoutingMode() == null
                ? AgentToolRouteMode.SELECTIVE
                : properties.getToolRoutingMode();
        return new AgentToolRouteDecision(step, AgentToolRouteStage.EXPLAIN_ONLY, mode,
                Set.of(), List.of(), "WRITE_LOCKED");
    }

    /** 指代词判定（§5.3 第 6 步）：供澄清 Loader 复用，与选择器共用同一常量正则。 */
    public static boolean hasReferenceCue(String message) {
        return message != null && !message.isEmpty() && REFERENCE_CUE.matcher(message).find();
    }

    // ---------------------------------------------------------------------
    // 内部实现
    // ---------------------------------------------------------------------

    private enum WriteIntent {
        /** 命中该组明确写动作词。 */
        EXPLICIT,
        /** 既未命中写动作词也未命中只读查询词，保守下发该组写工具。 */
        POSSIBLE,
        /** 未命中写动作词且命中只读查询词，不下发该组写工具。 */
        NONE
    }

    private List<AgentTool> selectInitialTools(AgentArea area, List<AgentTool> areaTools,
                                               Set<AgentToolGroup> detected, String message) {
        Map<AgentToolGroup, WriteIntent> intents = new EnumMap<>(AgentToolGroup.class);
        for (AgentToolGroup group : detected) {
            intents.put(group, writeIntent(group, message));
        }
        List<AgentTool> selected = new ArrayList<>();
        for (AgentTool tool : areaTools) {
            if (isBaseTool(area, tool)) {
                selected.add(tool);
                continue;
            }
            AgentToolGroup group = tool.group();
            if (group == null || !detected.contains(group)) {
                continue;
            }
            if (tool.type() == ToolType.READ_ONLY) {
                selected.add(tool);
            } else if ((tool.type() == ToolType.PREPARE || tool.type() == ToolType.GUIDE)
                    && intents.getOrDefault(group, WriteIntent.NONE) != WriteIntent.NONE) {
                selected.add(tool);
            }
        }
        return selected;
    }

    /**
     * 写意图三态（§9 D7）：页面上下文不产生写意图；空白消息视为 NONE（不因页面线索下发写工具）。
     */
    private WriteIntent writeIntent(AgentToolGroup group, String message) {
        if (message == null || message.isBlank()) {
            return WriteIntent.NONE;
        }
        String normalized = normalizeMessage(message);
        String withoutNegation = NEGATION_CLAUSE.matcher(normalized).replaceAll(" ");
        boolean queryHit = containsAny(normalized, QUERY_WORDS);
        // 通用动作词（标记/修改/新增等）即使与查询词同句也视为明确写意图
        boolean commonWriteHit = containsWriteWord(withoutNegation, COMMON_WRITE_WORDS);
        List<String> groupWriteWords = WRITE_WORDS.get(group);
        boolean groupWriteHit = groupWriteWords != null && containsWriteWord(withoutNegation, groupWriteWords);
        if (queryHit) {
            // 纯查询句中常见的域名词（退费/排课/请假等）不作为写意图依据，避免误下发写工具
            return commonWriteHit ? WriteIntent.EXPLICIT : WriteIntent.NONE;
        }
        if (commonWriteHit || groupWriteHit) {
            return WriteIntent.EXPLICIT;
        }
        return WriteIntent.POSSIBLE;
    }

    private boolean isBaseTool(AgentArea area, AgentTool tool) {
        if (area == null || tool == null) {
            return false;
        }
        List<String> base = BASE_TOOLS.get(area);
        return base != null && base.contains(tool.name());
    }

    /**
     * 分组是否已覆盖：仅“非基础工具”计入覆盖。基础只读工具恒下发（如 admin 的 bill_list 属 FINANCE），
     * 不能据此认为财务域已扩展，否则跨模块补发永远无法触发。
     */
    private boolean isGroupCovered(AgentToolRouteDecision current, AgentArea area, AgentToolGroup group) {
        if (current == null || group == null) {
            return false;
        }
        for (String name : current.toolNames()) {
            Optional<AgentTool> tool = toolRegistry.find(name);
            if (tool.isPresent() && tool.get().group() == group && !isBaseTool(area, tool.get())) {
                return true;
            }
        }
        return false;
    }

    private boolean isFullDecision(AgentToolRouteDecision current) {
        return current.mode() == AgentToolRouteMode.FULL
                || properties.getToolRoutingMode() == AgentToolRouteMode.FULL;
    }

    /** 补发前置约束：配置上限（0..2）、阶段枚举上限 2、步数预算（nextStep 必须在 1..maxSteps 内）。 */
    private boolean canExpand(int nextStep, int expansionsUsed) {
        int maxExpansions = properties.getToolRouteMaxExpansions();
        if (maxExpansions <= 0 || expansionsUsed < 0 || expansionsUsed >= maxExpansions) {
            return false;
        }
        if (expansionsUsed + 1 > 2) {
            return false;
        }
        int maxSteps = properties.getMaxSteps();
        return nextStep > 0 && nextStep <= maxSteps;
    }

    private static AgentToolRouteStage expansionStage(int expansionsUsed) {
        int ordinal = expansionsUsed + 1;
        if (ordinal == 1) {
            return AgentToolRouteStage.EXPANSION_1;
        }
        if (ordinal == 2) {
            return AgentToolRouteStage.EXPANSION_2;
        }
        return null;
    }

    /** 合并工具名并始终按 forArea(area) 名称序输出（区域白名单之外的名称被丢弃）。 */
    private List<String> mergeNames(AgentArea area, List<String> currentNames, List<String> extraNames) {
        Set<String> keep = new LinkedHashSet<>();
        if (currentNames != null) {
            keep.addAll(currentNames);
        }
        if (extraNames != null) {
            keep.addAll(extraNames);
        }
        List<String> merged = new ArrayList<>();
        for (AgentTool tool : toolRegistry.forArea(area)) {
            if (keep.contains(tool.name())) {
                merged.add(tool.name());
            }
        }
        return merged;
    }

    private static List<String> addedNames(List<String> currentNames, List<String> merged) {
        Set<String> current = currentNames == null ? Set.of() : new LinkedHashSet<>(currentNames);
        List<String> added = new ArrayList<>();
        for (String name : merged) {
            if (!current.contains(name)) {
                added.add(name);
            }
        }
        return added;
    }

    private Set<AgentToolGroup> sortedGroupsOfNames(List<String> toolNames) {
        Set<AgentToolGroup> found = EnumSet.noneOf(AgentToolGroup.class);
        if (toolNames != null) {
            for (String name : toolNames) {
                toolRegistry.find(name).map(AgentTool::group).ifPresent(found::add);
            }
        }
        List<AgentToolGroup> sorted = new ArrayList<>(found);
        sorted.sort(Comparator.comparing(AgentToolGroup::name));
        return new LinkedHashSet<>(sorted);
    }

    private static boolean areaHasGroup(List<AgentTool> areaTools, AgentToolGroup group) {
        for (AgentTool tool : areaTools) {
            if (tool.group() == group) {
                return true;
            }
        }
        return false;
    }

    private static void collectFieldNames(JsonNode data, Set<String> out) {
        if (data == null) {
            return;
        }
        if (data.isObject()) {
            data.fieldNames().forEachRemaining(out::add);
        } else if (data.isArray()) {
            int limit = Math.min(3, data.size());
            for (int i = 0; i < limit; i++) {
                JsonNode element = data.get(i);
                if (element != null && element.isObject()) {
                    element.fieldNames().forEachRemaining(out::add);
                }
            }
        }
    }

    private static String joinGroupsByPriority(Set<AgentToolGroup> groups) {
        StringBuilder builder = new StringBuilder();
        for (AgentToolGroup group : GROUP_PRIORITY) {
            if (groups.contains(group)) {
                if (builder.length() > 0) {
                    builder.append('+');
                }
                builder.append(group.name());
            }
        }
        return builder.toString();
    }

    private static AgentToolGroup firstByPriority(Set<AgentToolGroup> groups) {
        for (AgentToolGroup group : GROUP_PRIORITY) {
            if (groups.contains(group)) {
                return group;
            }
        }
        return null;
    }

    private static String normalizeMessage(String message) {
        return message == null ? "" : message.toLowerCase(Locale.ROOT);
    }

    private static String routeNameOf(AgentPageContext pageContext) {
        if (pageContext == null || pageContext.getRouteName() == null) {
            return "";
        }
        return pageContext.getRouteName().trim().toLowerCase(Locale.ROOT);
    }

    private static boolean studentClue(AgentPageContext pageContext, String route) {
        if (pageContext != null && pageContext.getStudentId() != null) {
            return true;
        }
        return route.startsWith("student") || route.startsWith("admin-student");
    }

    private static boolean teachingClue(AgentPageContext pageContext, String route) {
        if (pageContext != null && (pageContext.getLessonId() != null || pageContext.getSubjectId() != null
                || pageContext.getMonth() != null || pageContext.getDate() != null)) {
            return true;
        }
        return route.contains("schedule") || route.contains("slot") || route.contains("lesson")
                || route.contains("timetable");
    }

    private static boolean financeClue(AgentPageContext pageContext, String route) {
        if (pageContext != null && (pageContext.getBillId() != null || pageContext.getRefundId() != null
                || pageContext.getRefundPendingId() != null)) {
            return true;
        }
        return route.contains("bill") || route.contains("refund") || route.contains("finance")
                || route.contains("dashboard") || route.contains("report");
    }

    private static boolean containsAny(String text, List<String> words) {
        if (text == null || text.isEmpty() || words == null) {
            return false;
        }
        for (String word : words) {
            if (word != null && !word.isEmpty() && text.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsWriteWord(String text, List<String> words) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (String word : words) {
            if ("记".equals(word)) {
                if (JI_NOT_RECORD.matcher(text).find()) {
                    return true;
                }
            } else if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private static Map<AgentToolGroup, List<String>> buildGroupKeywords() {
        Map<AgentToolGroup, List<String>> map = new EnumMap<>(AgentToolGroup.class);
        map.put(AgentToolGroup.STUDENT, List.of(
                "学生", "学员", "档案", "姓名", "名字", "年级", "学校", "家长", "监护人", "电话",
                "手机号", "地址", "备注", "在读", "停课", "复课", "结课", "退课", "退学", "学生状态",
                "收费标准", "改价", "学费"));
        map.put(AgentToolGroup.TEACHING, List.of(
                "课次", "上课", "排课", "课表", "课程表", "时段", "今天", "今日", "明天", "昨天",
                "本周", "本月", "上月", "漏点", "漏签", "请假", "补课", "顺延", "课后记录", "作业",
                "反馈", "完成", "部分上课", "节", "课时", "调课", "纠错", "学科", "科目", "星期"));
        map.put(AgentToolGroup.FINANCE, List.of(
                "账单", "收费单", "收费", "费用", "退费", "退款", "退费单", "未挂账", "已收", "未收",
                "收款", "收入", "金额", "多少钱", "欠费", "缴费", "折价", "财务", "账务", "已退",
                "转账", "账单号"));
        map.put(AgentToolGroup.WORKBENCH, List.of(
                "工作台", "工作台首页", "待办", "概览", "总览", "今日待办", "提醒", "漏点提醒"));
        map.put(AgentToolGroup.GUIDANCE, List.of(
                "怎么操作", "在哪里", "入口", "怎么弄", "怎么改", "帮我完成", "指引", "引导", "跳转",
                "切到工作台", "切换区域", "批量", "撤销已收", "标记已退", "标记已转账", "暂停学生",
                "恢复学生", "结课", "退课", "复课"));
        return Collections.unmodifiableMap(map);
    }

    private static Map<AgentToolGroup, List<String>> buildWriteWords() {
        Map<AgentToolGroup, List<String>> map = new EnumMap<>(AgentToolGroup.class);
        map.put(AgentToolGroup.STUDENT, concat(COMMON_WRITE_WORDS, List.of(
                "建档", "编辑", "改价", "调整收费", "暂停", "恢复", "结课", "退课", "复课", "退费")));
        map.put(AgentToolGroup.TEACHING, concat(COMMON_WRITE_WORDS, List.of(
                "记为完成", "完成这节课", "部分上课", "请假", "纠错", "排课", "调课",
                "新增课后记录", "修改课后记录", "保存排课")));
        map.put(AgentToolGroup.FINANCE, concat(COMMON_WRITE_WORDS, List.of(
                "标记已收", "标记未收", "标记已退", "标记已转账", "撤销收款", "改价", "退费")));
        map.put(AgentToolGroup.WORKBENCH, List.copyOf(COMMON_WRITE_WORDS));
        map.put(AgentToolGroup.GUIDANCE, concat(COMMON_WRITE_WORDS, List.of(
                "怎么改", "帮我完成", "暂停", "恢复", "结课", "退课", "复课", "撤销", "批量",
                "切换区域", "切换", "切到")));
        return Collections.unmodifiableMap(map);
    }

    private static Map<AgentToolGroup, Set<String>> buildReadResultKeys() {
        Map<AgentToolGroup, Set<String>> map = new EnumMap<>(AgentToolGroup.class);
        map.put(AgentToolGroup.FINANCE, Set.of(
                "billId", "billNo", "bills", "unpaidBills", "billItems", "billTotalAmount",
                "receivableAmount", "refundId", "refunds", "refundPending", "pendingRefunds"));
        map.put(AgentToolGroup.TEACHING, Set.of(
                "lessonId", "lessons", "lessonCount", "todayLessons", "schedule", "slots",
                "slotId", "lessonStatus", "lessonTime"));
        map.put(AgentToolGroup.STUDENT, Set.of("studentId", "students", "studentName", "studentStatus"));
        map.put(AgentToolGroup.WORKBENCH, Set.of("todos", "overview", "pendingTodos", "todayLessonCount"));
        return Collections.unmodifiableMap(map);
    }

    private static List<String> concat(List<String> base, List<String> extra) {
        List<String> merged = new ArrayList<>(base);
        merged.addAll(extra);
        return List.copyOf(merged);
    }
}
