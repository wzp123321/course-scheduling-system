package com.css.agent.tool;

import com.css.agent.config.AgentProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 工具结果整形：按 AgentProperties.toolResultMaxItems / toolResultMaxChars 截断，
 * 从尾部丢弃数组项（保持前缀/顺序），并返回 truncated=true、total=总数与"请缩小查询范围"提示。
 */
@Component
public class ToolResultShaper {

    private final AgentProperties properties;
    private final ObjectMapper objectMapper;

    public ToolResultShaper(AgentProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public ToolOutcome shape(ToolOutcome outcome) {
        if (outcome == null || !outcome.ok() || outcome.data() == null || outcome.data().isNull()) {
            return outcome;
        }
        JsonNode data = outcome.data().deepCopy();
        int maxItems = Math.max(1, properties.getToolResultMaxItems());
        int maxChars = Math.max(200, properties.getToolResultMaxChars());

        List<ArrayNode> arrays = new ArrayList<>();
        collectArrays(data, arrays);
        long inferredTotal = 0L;
        for (ArrayNode array : arrays) {
            inferredTotal = Math.max(inferredTotal, array.size());
        }
        Long total = outcome.total() != null ? outcome.total() : (inferredTotal > 0L ? inferredTotal : null);

        boolean changed = false;
        for (ArrayNode array : arrays) {
            while (array.size() > maxItems) {
                array.remove(array.size() - 1);
                changed = true;
            }
        }

        int guard = 0;
        while (serializedLength(data) > maxChars && guard < 100_000) {
            guard++;
            List<ArrayNode> current = new ArrayList<>();
            collectArrays(data, current);
            ArrayNode target = null;
            for (int i = current.size() - 1; i >= 0; i--) {
                if (current.get(i).size() > 0) {
                    target = current.get(i);
                    break;
                }
            }
            if (target == null) {
                // 没有可裁剪的数组：退化为最小错误提示（不泄露超长原文）
                ObjectNode fallback = JsonNodeFactory.instance.objectNode();
                fallback.put("message", "结果超过上限，请缩小查询范围后重试");
                fallback.put("truncated", true);
                data = fallback;
                changed = true;
                break;
            }
            target.remove(target.size() - 1);
            changed = true;
        }

        if (!changed) {
            return outcome;
        }
        String notice = total == null
                ? "结果已截断，请缩小查询范围（指定月份、日期、学科或使用分页后重试）。"
                : "结果已截断：共 " + total + " 条，仅返回其中一部分。请缩小查询范围（指定月份、日期、学科或使用分页后重试）。";
        return outcome.withData(data).withTruncated(true, total, notice);
    }

    private void collectArrays(JsonNode node, List<ArrayNode> arrays) {
        if (node == null) {
            return;
        }
        if (node.isArray()) {
            arrays.add((ArrayNode) node);
            for (JsonNode child : node) {
                collectArrays(child, arrays);
            }
        } else if (node.isObject()) {
            java.util.Iterator<JsonNode> it = node.elements();
            while (it.hasNext()) {
                collectArrays(it.next(), arrays);
            }
        }
    }

    private int serializedLength(JsonNode data) {
        try {
            return objectMapper.writeValueAsString(data).length();
        } catch (Exception ex) {
            return Integer.MAX_VALUE;
        }
    }
}
