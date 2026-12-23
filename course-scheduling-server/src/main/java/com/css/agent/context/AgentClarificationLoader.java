package com.css.agent.context;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.agent.entity.AgentMessage;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.tool.ClarifyCandidate;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 从 agent_message.meta_json.clarification 读取上一轮澄清候选（design-detail §3.4）。
 * 只读取当前教师、当前会话、当前用户消息之前最近一条带候选的 ASSISTANT 消息；
 * 候选只用于限定下一轮指代范围，后续仍需重新校验归属/状态。
 */
@Component
public class AgentClarificationLoader {

    private static final int MAX_CANDIDATES = 30;
    private static final List<String> ALLOWED_TYPES = List.of("STUDENT", "LESSON", "BILL", "REFUND", "REFUND_PENDING");

    private final AgentMessageMapper messageMapper;
    private final ObjectMapper objectMapper;

    public AgentClarificationLoader(AgentMessageMapper messageMapper, ObjectMapper objectMapper) {
        this.messageMapper = messageMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 读取当前用户消息之前最近的上一条带澄清候选的助手消息。
     *
     * @param beforeMessageId 当前用户消息 ID（不含）；null 表示取最新
     */
    public AgentClarificationContext loadBefore(Long conversationId, Long teacherId, Long beforeMessageId) {
        if (conversationId == null || teacherId == null) {
            return AgentClarificationContext.empty();
        }
        LambdaQueryWrapper<AgentMessage> query = new LambdaQueryWrapper<AgentMessage>()
                .eq(AgentMessage::getConversationId, conversationId)
                .eq(AgentMessage::getTeacherId, teacherId)
                .eq(AgentMessage::getRole, "ASSISTANT")
                .isNotNull(AgentMessage::getMetaJson)
                .orderByDesc(AgentMessage::getId)
                .last("LIMIT 10");
        if (beforeMessageId != null) {
            query.lt(AgentMessage::getId, beforeMessageId);
        }
        List<AgentMessage> messages = messageMapper.selectList(query);
        if (messages == null) {
            return AgentClarificationContext.empty();
        }
        for (AgentMessage message : messages) {
            AgentClarificationContext context = parse(message.getMetaJson());
            if (!context.isEmpty()) {
                return context;
            }
        }
        return AgentClarificationContext.empty();
    }

    public AgentClarificationContext loadLatest(Long conversationId, Long teacherId) {
        return loadBefore(conversationId, teacherId, null);
    }

    /** 解析 meta_json；结构非法时返回空上下文（不影响运行）。 */
    public AgentClarificationContext parse(String metaJson) {
        if (metaJson == null || metaJson.isBlank()) {
            return AgentClarificationContext.empty();
        }
        try {
            JsonNode root = objectMapper.readTree(metaJson);
            JsonNode clarification = root == null ? null : root.get("clarification");
            if (clarification == null || !clarification.isObject()) {
                return AgentClarificationContext.empty();
            }
            String sourceTool = text(clarification.get("sourceTool"));
            String fingerprint = text(clarification.get("queryFingerprint"));
            JsonNode candidatesNode = clarification.get("candidates");
            if (candidatesNode == null || !candidatesNode.isArray()) {
                return AgentClarificationContext.empty();
            }
            List<ClarifyCandidate> candidates = new ArrayList<>();
            for (JsonNode node : candidatesNode) {
                if (candidates.size() >= MAX_CANDIDATES) {
                    break;
                }
                if (!node.isObject()) {
                    continue;
                }
                String type = text(node.get("type"));
                JsonNode idNode = node.get("id");
                if (type == null || !ALLOWED_TYPES.contains(type) || idNode == null || !idNode.isIntegralNumber()
                        || idNode.asLong() <= 0) {
                    continue;
                }
                String label = text(node.get("label"));
                if (label == null) {
                    label = type + "#" + idNode.asLong();
                }
                candidates.add(new ClarifyCandidate(type, idNode.asLong(), label, text(node.get("hint"))));
            }
            if (candidates.isEmpty()) {
                return AgentClarificationContext.empty();
            }
            return new AgentClarificationContext(sourceTool, fingerprint, candidates);
        } catch (Exception ex) {
            return AgentClarificationContext.empty();
        }
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || !node.isTextual()) {
            return null;
        }
        String text = node.asText().trim();
        return text.isEmpty() ? null : text;
    }
}
