package com.css.agent.policy;

import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ToolCallException;
import com.css.agent.tool.ToolErrorCode;
import com.css.agent.tool.ToolType;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 澄清候选策略：PREPARE/GUIDE 引用的同类型对象 ID 必须落在当前有效候选集合内；
 * 候选只来自服务端只读工具，下一轮仍重新校验归属/状态（由动作/引导工具自己查询）。
 */
@Component
public class AgentClarificationPolicy {

    /**
     * 工具参数名 → 候选对象类型。覆盖单值引用、批量数组引用（studentIds/billIds 等批量的引导工具）
     * 及排课变更中的 originLessonId 别名；任意嵌套层级都按此表识别。
     */
    public static final Map<String, String> ARG_TO_CANDIDATE_TYPE;

    static {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("studentId", "STUDENT");
        map.put("studentIds", "STUDENT");
        map.put("lessonId", "LESSON");
        map.put("lessonIds", "LESSON");
        map.put("originLessonId", "LESSON");
        map.put("billId", "BILL");
        map.put("billIds", "BILL");
        map.put("refundId", "REFUND");
        map.put("refundIds", "REFUND");
        map.put("refundPendingId", "REFUND_PENDING");
        map.put("refundPendingIds", "REFUND_PENDING");
        ARG_TO_CANDIDATE_TYPE = Map.copyOf(map);
    }

    public List<ClarifyCandidate> activeCandidates(AgentToolContext ctx) {
        if (ctx == null || ctx.getActiveCandidates() == null) {
            return List.of();
        }
        return ctx.getActiveCandidates();
    }

    /** 当前候选集合中是否存在该类型（类型 → 候选 ID 集合）。 */
    public Map<String, Set<Long>> candidateIdsByType(AgentToolContext ctx) {
        Map<String, Set<Long>> byType = new LinkedHashMap<>();
        for (ClarifyCandidate candidate : activeCandidates(ctx)) {
            if (candidate == null || candidate.type() == null || candidate.id() == null) {
                continue;
            }
            byType.computeIfAbsent(candidate.type(), key -> new HashSet<>()).add(candidate.id());
        }
        return byType;
    }

    /**
     * 校验 PREPARE/GUIDE 的引用：当候选类型存在时，引用 ID 必须在该类型的候选集合内。
     * <p>递归遍历对象与数组（如排课 prepare 的 {@code changes[].studentId}、批量引导的
     * {@code studentIds[]}）；仅当该类型存在候选时约束，首次无候选的 PREPARE/GUIDE 不拒绝。
     * 数值上等于整数的 JSON 数字（如 11.0）同样按整数 ID 校验，避免借 schema 的 integer 兼容性绕过。</p>
     *
     * @throws ToolCallException CANDIDATE_NOT_ALLOWED，消息带字段路径（如 {@code $.changes[0].studentId}）
     */
    public void assertReferenceAllowed(AgentToolContext ctx, AgentTool tool, JsonNode arguments) {
        if (tool == null || tool.type() == ToolType.READ_ONLY || arguments == null || !arguments.isObject()) {
            return;
        }
        Map<String, Set<Long>> byType = candidateIdsByType(ctx);
        if (byType.isEmpty()) {
            return;
        }
        validateNode(arguments, "$", byType);
    }

    private void validateNode(JsonNode node, String path, Map<String, Set<Long>> byType) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                String fieldPath = path + "." + field.getKey();
                String candidateType = ARG_TO_CANDIDATE_TYPE.get(field.getKey());
                if (candidateType != null) {
                    assertValuesAllowed(field.getValue(), candidateType, fieldPath, byType);
                }
                validateNode(field.getValue(), fieldPath, byType);
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                validateNode(node.get(i), path + "[" + i + "]", byType);
            }
        }
    }

    /** 单值、整数数组（含嵌套数组）都按同一类型校验；非整数交给 schema 校验处理。 */
    private void assertValuesAllowed(JsonNode value, String candidateType, String path,
                                     Map<String, Set<Long>> byType) {
        Set<Long> allowed = byType.get(candidateType);
        if (allowed == null || allowed.isEmpty() || value == null || value.isNull()) {
            return;
        }
        if (value.isArray()) {
            for (int i = 0; i < value.size(); i++) {
                assertValuesAllowed(value.get(i), candidateType, path + "[" + i + "]", byType);
            }
            return;
        }
        Long id = integralId(value);
        if (id != null && !allowed.contains(id)) {
            throw new ToolCallException(ToolErrorCode.CANDIDATE_NOT_ALLOWED,
                    "引用的对象不在当前澄清候选中，请重新查询并选择候选对象（字段：" + path + "）");
        }
    }

    /** 整数值（包括 11.0 这类数值为整数的 JSON 浮点写法）；不是整数或超出 long 时返回 null。 */
    private static Long integralId(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isIntegralNumber()) {
            return value.canConvertToLong() ? Long.valueOf(value.asLong()) : null;
        }
        if (value.isNumber()) {
            try {
                BigDecimal decimal = value.decimalValue();
                if (decimal.stripTrailingZeros().scale() <= 0) {
                    return decimal.longValueExact();
                }
            } catch (ArithmeticException | NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
