package com.css.agent.action;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 稳定 canonical JSON 与动作 revision / 影响摘要的 SHA-256 工具。 */
@Component
public class AgentActionRevisionService {

    private final ObjectMapper objectMapper;

    public AgentActionRevisionService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 对象 key 字典序、无空白、UTF-8；数组保持定义顺序。 */
    public String canonicalJson(Object value) {
        if (value == null) {
            return "null";
        }
        JsonNode node = value instanceof JsonNode n ? n : objectMapper.valueToTree(value);
        try {
            return objectMapper.writeValueAsString(sortNode(node));
        } catch (Exception ex) {
            throw new IllegalStateException("canonical JSON 序列化失败", ex);
        }
    }

    private JsonNode sortNode(JsonNode node) {
        if (node == null || node.isNull() || node.isValueNode()) {
            return node;
        }
        if (node.isArray()) {
            ArrayNode array = JsonNodeFactory.instance.arrayNode();
            for (JsonNode item : node) {
                array.add(sortNode(item));
            }
            return array;
        }
        ObjectNode sorted = JsonNodeFactory.instance.objectNode();
        TreeMap<String, JsonNode> fields = new TreeMap<>();
        Iterator<Map.Entry<String, JsonNode>> it = node.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            fields.put(e.getKey(), sortNode(e.getValue()));
        }
        for (Map.Entry<String, JsonNode> e : fields.entrySet()) {
            sorted.set(e.getKey(), e.getValue());
        }
        return sorted;
    }

    public String revision(ActionKind kind, Object canonicalPayload, String toolSchemaVersion,
                           String previewSchemaVersion) {
        // String 入参视为已经序列化好的 canonical JSON 文本（不二次加引号转义）；其他对象/JsonNode 现场规范化。
        String canonical = canonicalPayload instanceof String s ? s : canonicalJson(canonicalPayload);
        String text = "agent-action-revision:v1\n" + kind.code() + "\n" + toolSchemaVersion + "\n"
                + previewSchemaVersion + "\n" + canonical;
        return sha256Hex(text);
    }

    public String revision(ActionKind kind, JsonNode canonicalPayload, String toolSchemaVersion,
                           String previewSchemaVersion) {
        return revision(kind, (Object) canonicalPayload, toolSchemaVersion, previewSchemaVersion);
    }

    public String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 计算失败", ex);
        }
    }

    /** 对数组按单项 canonical JSON 字符串排序（用于 impacts/warnings/conflicts/affectedBillMonths 等语义集合）。 */
    public JsonNode sortArrayByCanonical(JsonNode array) {
        if (array == null || !array.isArray()) {
            return array;
        }
        List<JsonNode> items = new ArrayList<>();
        for (JsonNode node : array) {
            items.add(node);
        }
        items.sort((a, b) -> canonicalJson(a).compareTo(canonicalJson(b)));
        ArrayNode out = JsonNodeFactory.instance.arrayNode();
        for (JsonNode node : items) {
            out.add(node);
        }
        return out;
    }
}
