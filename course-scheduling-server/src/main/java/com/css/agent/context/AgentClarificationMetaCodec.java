package com.css.agent.context;

import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.AgentToolRegistry;
import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ClarifyCandidateBlock;
import com.css.agent.tool.ToolType;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * {@code meta_json.clarification} 生命周期字段（createdAt / turnIndex / topicGroup）与可选 selectionMode
 * 的编解码与常量（design-detail §1.2 / §2.2 / §5.1）。
 * <p>时间统一按东八区 {@code yyyy-MM-dd HH:mm:ss} 文本写入，与事件 payload 时间格式一致；解析失败返回 null，由调用方按无效候选处理。</p>
 */
public final class AgentClarificationMetaCodec {

    /** 澄清块创建时间字段。 */
    public static final String F_CREATED_AT = "createdAt";
    /** 触发该澄清块时的用户轮次（会话内 USER 消息 1 起序号）。 */
    public static final String F_TURN_INDEX = "turnIndex";
    /** 澄清话题分组（由 sourceTool 分组或候选 type 推导）。 */
    public static final String F_TOPIC_GROUP = "topicGroup";
    /** 候选选择模式（可选字段；SINGLE 单选，MULTIPLE 多选）。 */
    public static final String F_SELECTION_MODE = "selectionMode";
    /** 单选候选模式。 */
    public static final String MODE_SINGLE = "SINGLE";
    /** 多选候选模式。 */
    public static final String MODE_MULTIPLE = "MULTIPLE";

    /** 东八区无时区时间文本格式。 */
    public static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 未知话题分组；加载时视为无效候选。 */
    public static final String TOPIC_UNKNOWN = "UNKNOWN";

    /** 生命周期判定允许的话题分组（GUIDANCE/UNKNOWN 不允许复用）。 */
    static final Set<String> VALID_TOPIC_GROUPS = Set.of("STUDENT", "TEACHING", "FINANCE", "WORKBENCH");

    /** 字段投影类数组参数（如 student_get.fields）不代表批量对象选择。 */
    private static final Set<String> PROJECTION_KEYS = Set.of("fields", "includeFields", "columns");

    private AgentClarificationMetaCodec() {
    }

    /** 格式化 createdAt 为 {@code yyyy-MM-dd HH:mm:ss}；null 返回 null。 */
    public static String formatCreatedAt(LocalDateTime createdAt) {
        return createdAt == null ? null : createdAt.format(TIME_FORMAT);
    }

    /** 解析 createdAt；为空或格式非法返回 null（不抛异常）。 */
    public static LocalDateTime parseCreatedAt(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return LocalDateTime.parse(trimmed, TIME_FORMAT);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    /**
     * 推导澄清话题分组：先按 sourceTool 在注册表中的工具分组，再按候选 type 映射
     * （STUDENT→STUDENT、LESSON→TEACHING、BILL/REFUND/REFUND_PENDING→FINANCE），仍未知返回 {@code UNKNOWN}。
     */
    public static String topicGroupOf(ClarifyCandidateBlock block, AgentToolRegistry registry) {
        if (block == null) {
            return TOPIC_UNKNOWN;
        }
        if (registry != null && block.sourceTool() != null) {
            AgentTool tool = registry.find(block.sourceTool()).orElse(null);
            if (tool != null && tool.group() != null) {
                return tool.group().name();
            }
        }
        List<ClarifyCandidate> candidates = block.candidates();
        if (candidates != null) {
            for (ClarifyCandidate candidate : candidates) {
                if (candidate == null || candidate.type() == null) {
                    continue;
                }
                String mapped = topicGroupOfType(candidate.type());
                if (!TOPIC_UNKNOWN.equals(mapped)) {
                    return mapped;
                }
            }
        }
        return TOPIC_UNKNOWN;
    }

    /**
     * 按来源只读工具的批量入参特征判定候选选择模式（design-detail §1.2）。
     * <p>仅当 {@code sourceTool} 在工具注册表中存在且类型为 {@link ToolType#READ_ONLY} 时判定；
     * 入参含集合/批量字段（如 {@code studentIds} / {@code ids} / {@code slotIds} 或集合类型值、
     * 多个查询对象）→ {@code MULTIPLE}；否则 {@code SINGLE}；
     * block/toolArguments 为空、来源工具非只读或注册表无法判定 → {@code null}。</p>
     */
    public static String selectionModeOf(ClarifyCandidateBlock block, Map<String, ?> toolArguments,
                                         AgentToolRegistry registry) {
        if (block == null || toolArguments == null || toolArguments.isEmpty()) {
            return null;
        }
        if (!isReadOnlySourceTool(block, registry)) {
            return null;
        }
        for (Map.Entry<String, ?> entry : toolArguments.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().trim().toLowerCase(Locale.ROOT);
            Object value = entry.getValue();
            if (key.isEmpty() || value == null) {
                continue;
            }
            int size = collectionSize(value);
            boolean batchIdsKey = key.endsWith("ids") || key.endsWith("idlist") || key.contains("batch");
            if (batchIdsKey && (size > 0 || isQueryObject(value))) {
                return MODE_MULTIPLE;
            }
            if (size > 1 && !PROJECTION_KEYS.contains(key)) {
                return MODE_MULTIPLE;
            }
            if (size > 0 && containsQueryObject(value)) {
                return MODE_MULTIPLE;
            }
            if (isQueryObject(value) && ("queries".equals(key) || "queryobjects".equals(key)
                    || "items".equals(key) || "requests".equals(key))) {
                return MODE_MULTIPLE;
            }
        }
        return MODE_SINGLE;
    }

    /** 来源工具必须是注册表中明确标记为只读的工具；缺失/未知/非只读一律视为无法判定。 */
    private static boolean isReadOnlySourceTool(ClarifyCandidateBlock block, AgentToolRegistry registry) {
        if (registry == null || block.sourceTool() == null || block.sourceTool().isBlank()) {
            return false;
        }
        AgentTool tool = registry.find(block.sourceTool()).orElse(null);
        return tool != null && tool.type() == ToolType.READ_ONLY;
    }

    /** 写入三个生命周期字段；缺失值写为 JSON null，加载时按字段不完整失效。 */
    public static void writeLifecycle(ObjectNode clarification, LocalDateTime createdAt, Integer turnIndex, String topicGroup) {
        if (clarification == null) {
            return;
        }
        if (createdAt == null) {
            clarification.putNull(F_CREATED_AT);
        } else {
            clarification.put(F_CREATED_AT, formatCreatedAt(createdAt));
        }
        if (turnIndex == null) {
            clarification.putNull(F_TURN_INDEX);
        } else {
            clarification.put(F_TURN_INDEX, turnIndex);
        }
        if (topicGroup == null) {
            clarification.putNull(F_TOPIC_GROUP);
        } else {
            clarification.put(F_TOPIC_GROUP, topicGroup);
        }
    }

    /** 写入三个生命周期字段及可选 selectionMode；委托三参方法，selectionMode 为空时写 null。 */
    public static void writeLifecycle(ObjectNode clarification, LocalDateTime createdAt, Integer turnIndex,
                                      String topicGroup, String selectionMode) {
        writeLifecycle(clarification, createdAt, turnIndex, topicGroup);
        if (clarification != null) {
            if (selectionMode == null) {
                clarification.putNull(F_SELECTION_MODE);
            } else {
                clarification.put(F_SELECTION_MODE, selectionMode);
            }
        }
    }

    /** topicGroup 是否属于可复用的四个话题分组。 */
    static boolean isValidTopicGroup(String topicGroup) {
        return topicGroup != null && VALID_TOPIC_GROUPS.contains(topicGroup);
    }

    private static String topicGroupOfType(String type) {
        switch (type) {
            case "STUDENT":
                return AgentToolGroup.STUDENT.name();
            case "LESSON":
                return AgentToolGroup.TEACHING.name();
            case "BILL":
            case "REFUND":
            case "REFUND_PENDING":
                return AgentToolGroup.FINANCE.name();
            default:
                return TOPIC_UNKNOWN;
        }
    }

    /** 集合/数组元素数量；非集合返回 0。 */
    private static int collectionSize(Object value) {
        if (value instanceof Collection<?> c) {
            return c.size();
        }
        if (value instanceof Object[] a) {
            return a.length;
        }
        if (value instanceof int[] a) {
            return a.length;
        }
        if (value instanceof long[] a) {
            return a.length;
        }
        return 0;
    }

    /** 是否表示单个查询对象（嵌套 Map）。 */
    private static boolean isQueryObject(Object value) {
        return value instanceof Map<?, ?>;
    }

    /** 集合/数组中是否包含查询对象。 */
    private static boolean containsQueryObject(Object value) {
        if (value instanceof Collection<?> c) {
            return c.stream().anyMatch(AgentClarificationMetaCodec::isQueryObject);
        }
        if (value instanceof Object[] a) {
            for (Object item : a) {
                if (isQueryObject(item)) {
                    return true;
                }
            }
        }
        return false;
    }
}
