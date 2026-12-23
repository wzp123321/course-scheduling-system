package com.css.agent.action;

import com.css.agent.vo.AgentActionPreviewVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * 用户可见预览的稳定影响摘要。
 * <p>移除所有易变字段后的完整 preview 即 {@code ImpactSnapshot}；语义集合字段按 canonical JSON 排序，
 * 但 changes / schedule.items / guide.links 保持定义顺序。</p>
 */
@Component
public class AgentActionImpactService {

    private static final Set<String> SORTED_ARRAY_FIELDS = Set.of(
            "impacts", "warnings", "conflicts", "affectedBillMonths", "objects");

    private final ObjectMapper objectMapper;
    private final AgentActionRevisionService revisionService;

    public AgentActionImpactService(ObjectMapper objectMapper, AgentActionRevisionService revisionService) {
        this.objectMapper = objectMapper;
        this.revisionService = revisionService;
    }

    /** 对完整 preview 做稳定快照后计算 {@code agent-impact:v1\n<canonicalJson>} 的 SHA-256。 */
    public String digest(AgentActionPreviewVO preview) {
        if (preview == null) {
            throw new IllegalArgumentException("preview 不能为空");
        }
        JsonNode snapshot = snapshot(preview);
        return revisionService.sha256Hex("agent-impact:v1\n" + revisionService.canonicalJson(snapshot));
    }

    /** 返回不含 actionId/runId/status/createdAt/expiresAt/revision 等易变字段的规范化预览。 */
    public AgentActionPreviewVO canonicalize(AgentActionPreviewVO preview) {
        if (preview == null) {
            return null;
        }
        try {
            return objectMapper.treeToValue(snapshot(preview), AgentActionPreviewVO.class);
        } catch (Exception ex) {
            return preview;
        }
    }

    /** 完整用户可见 preview 的稳定快照（不读取任何易变元数据）。 */
    public JsonNode snapshot(AgentActionPreviewVO preview) {
        JsonNode tree = objectMapper.valueToTree(preview);
        if (tree instanceof ObjectNode object) {
            stripVolatile(object);
        }
        return normalize(tree);
    }

    private void stripVolatile(ObjectNode object) {
        for (Iterator<Map.Entry<String, JsonNode>> it = object.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> e = it.next();
            String key = e.getKey();
            if (Set.of("actionId", "runId", "status", "createdAt", "expiresAt", "revision", "impactDigest",
                    "confirmedAt", "executedAt", "errorCode", "errorMessage", "traceId").contains(key)) {
                it.remove();
            }
        }
    }

    private JsonNode normalize(JsonNode node) {
        if (node == null || node.isNull() || node.isValueNode()) {
            return node;
        }
        if (node.isArray()) {
            com.fasterxml.jackson.databind.node.ArrayNode out =
                    com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
            for (JsonNode item : node) {
                out.add(normalize(item));
            }
            return out;
        }
        ObjectNode out = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        Iterator<Map.Entry<String, JsonNode>> it = node.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            JsonNode value = normalize(e.getValue());
            if (SORTED_ARRAY_FIELDS.contains(e.getKey())) {
                value = revisionService.sortArrayByCanonical(value);
            }
            out.set(e.getKey(), value);
        }
        return out;
    }
}
