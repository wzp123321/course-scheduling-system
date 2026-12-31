package com.css.agent.context;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentMessage;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.AgentToolRouteSelector;
import com.css.agent.tool.ClarifyCandidate;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 从 agent_message.meta_json.clarification 读取上一轮澄清候选并判定生命周期（design-detail §5.3）。
 * <p>只认当前用户消息之前最近一条 ASSISTANT 消息；依次校验结构、生命周期字段完整性、TTL、轮次差与话题一致性，
 * 任一不满足即返回空上下文（不抛异常、不影响运行；旧格式 meta_json 因缺三字段自动失效，不清理历史）。</p>
 */
@Component
public class AgentClarificationLoader {

    private static final Logger log = LoggerFactory.getLogger(AgentClarificationLoader.class);

    private static final int MAX_CANDIDATES = 30;
    private static final List<String> ALLOWED_TYPES = List.of("STUDENT", "LESSON", "BILL", "REFUND", "REFUND_PENDING");
    private static final String F_SOURCE_TOOL = "sourceTool";
    private static final String F_QUERY_FINGERPRINT = "queryFingerprint";
    private static final String ROLE_ASSISTANT = "ASSISTANT";
    private static final String ROLE_USER = "USER";

    private final AgentMessageMapper messageMapper;
    private final ObjectMapper objectMapper;
    private final AgentProperties properties;
    private final AgentToolRouteSelector routeSelector;
    private final Clock clock;

    public AgentClarificationLoader(AgentMessageMapper messageMapper, ObjectMapper objectMapper,
                                    AgentProperties properties, AgentToolRouteSelector routeSelector, Clock clock) {
        this.messageMapper = messageMapper;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.routeSelector = routeSelector;
        this.clock = clock;
    }

    /**
     * 按 §5.3 六步判定加载当前消息可沿用的澄清候选。
     *
     * @param conversationId  会话 ID
     * @param teacherId       教师 ID
     * @param currentMessage  当前用户消息正文（仅用于话题/指代判定，不写日志）
     * @param pageContext     页面上下文（仅用于话题分组判定，可为空对象）
     * @param beforeMessageId 当前用户消息 ID（不含）；null 表示不限制
     * @return 有效候选上下文；任一校验失败返回 {@link AgentClarificationContext#empty()}
     */
    public AgentClarificationContext loadBefore(Long conversationId, Long teacherId, String currentMessage,
                                                AgentPageContext pageContext, Long beforeMessageId) {
        if (conversationId == null || teacherId == null) {
            return AgentClarificationContext.empty();
        }
        try {
            // 第 1 步：只认当前消息之前最近一条 ASSISTANT 消息，不再向前扫描。
            AgentMessage latest = findLatestAssistantMessage(conversationId, teacherId, beforeMessageId);
            if (latest == null) {
                return AgentClarificationContext.empty();
            }
            // 第 2、3 步：结构解析 + 生命周期三字段完整性与类型校验。
            AgentClarificationContext candidate = parse(latest.getMetaJson());
            if (candidate.isEmpty()) {
                return AgentClarificationContext.empty();
            }
            // 第 4 步：TTL 判定（age == TTL 仍有效；age < 0 或 > TTL 失效）。
            LocalDateTime now = LocalDateTime.now(clock);
            Duration age = Duration.between(candidate.createdAt(), now);
            if (age.isNegative() || age.getSeconds() > properties.getClarificationTtlSeconds()) {
                return AgentClarificationContext.empty();
            }
            // 第 5 步：轮次判定（1 <= gap <= clarificationMaxTurns；maxTurns=0 全部失效）。
            int currentTurnIndex = countUserTurnsOrThrow(conversationId, teacherId, beforeMessageId);
            int gap = currentTurnIndex - candidate.turnIndex();
            if (gap < 1 || gap > properties.getClarificationMaxTurns()) {
                return AgentClarificationContext.empty();
            }
            // 第 6 步：话题一致性判定（复用选择器的分组检测与指代词规则）。
            if (!topicMatches(candidate.topicGroup(), currentMessage, pageContext)) {
                return AgentClarificationContext.empty();
            }
            return candidate;
        } catch (Exception ex) {
            // 只记录异常类型与会话 id，不记录 meta 原文或消息正文。
            log.warn("澄清候选加载异常 conversationId={} exception={}", conversationId, ex.getClass().getSimpleName());
            return AgentClarificationContext.empty();
        }
    }

    /** 保留兼容入口：无当前消息/上下文时按 §5.3 语义不返回候选。 */
    public AgentClarificationContext loadLatest(Long conversationId, Long teacherId) {
        return loadBefore(conversationId, teacherId, null, null, null);
    }

    /**
     * 解析 meta_json 并严格校验生命周期三字段（design-detail §5.3 第 2、3 步）；供测试与加载共用。
     * <p>缺少任一生命周期字段、类型/格式非法、topicGroup 不在四个话题分组内或候选为空均返回空上下文。
     * 可选 {@code selectionMode} 及未知值按兼容语义忽略，不参与校验，也不进入 {@code toBlock()} 模型提示（§1.2）。</p>
     */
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
            LocalDateTime createdAt = AgentClarificationMetaCodec.parseCreatedAt(
                    text(clarification.get(AgentClarificationMetaCodec.F_CREATED_AT)));
            Integer turnIndex = positiveInt(clarification.get(AgentClarificationMetaCodec.F_TURN_INDEX));
            String topicGroup = text(clarification.get(AgentClarificationMetaCodec.F_TOPIC_GROUP));
            if (createdAt == null || turnIndex == null || !AgentClarificationMetaCodec.isValidTopicGroup(topicGroup)) {
                return AgentClarificationContext.empty();
            }
            String sourceTool = text(clarification.get(F_SOURCE_TOOL));
            String fingerprint = text(clarification.get(F_QUERY_FINGERPRINT));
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
            return new AgentClarificationContext(sourceTool, fingerprint, candidates, createdAt, turnIndex, topicGroup);
        } catch (Exception ex) {
            log.warn("澄清候选元数据解析异常 exception={}", ex.getClass().getSimpleName());
            return AgentClarificationContext.empty();
        }
    }

    /**
     * 统计会话内截止指定消息（含）的 USER 消息条数（design-detail §5.2）；结果至少为 1。
     * <p>计数异常只记录告警并返回 1，不阻断调用方；需要感知异常时由加载路径另行处理。</p>
     */
    public int countUserTurns(Long conversationId, Long teacherId, Long beforeOrAtMessageId) {
        if (conversationId == null || teacherId == null) {
            return 1;
        }
        try {
            return countUserTurnsOrThrow(conversationId, teacherId, beforeOrAtMessageId);
        } catch (Exception ex) {
            log.warn("用户轮次统计异常 conversationId={} exception={}", conversationId, ex.getClass().getSimpleName());
            return 1;
        }
    }

    /**
     * 统计会话内截止指定消息（含）的 USER 消息条数（design-detail §5.2）；成功返回计数（至少 1）。
     * <p>计数异常（SQL 失败等）时仅记录告警（会话 id + 异常类型）并返回 {@code null}，
     * 供写侧将 {@code meta_json.clarification.turnIndex} 记为 null，使该候选下一轮自动失效；不阻断调用方。</p>
     */
    public Integer countUserTurnsOrNull(Long conversationId, Long teacherId, Long beforeOrAtMessageId) {
        if (conversationId == null || teacherId == null) {
            return null;
        }
        try {
            return countUserTurnsOrThrow(conversationId, teacherId, beforeOrAtMessageId);
        } catch (Exception ex) {
            log.warn("用户轮次统计异常 conversationId={} exception={}", conversationId, ex.getClass().getSimpleName());
            return null;
        }
    }

    private AgentMessage findLatestAssistantMessage(Long conversationId, Long teacherId, Long beforeMessageId) {
        LambdaQueryWrapper<AgentMessage> query = new LambdaQueryWrapper<AgentMessage>()
                .eq(AgentMessage::getConversationId, conversationId)
                .eq(AgentMessage::getTeacherId, teacherId)
                .eq(AgentMessage::getRole, ROLE_ASSISTANT)
                .orderByDesc(AgentMessage::getId)
                .last("LIMIT 1");
        if (beforeMessageId != null) {
            query.lt(AgentMessage::getId, beforeMessageId);
        }
        return messageMapper.selectOne(query);
    }

    private boolean topicMatches(String topicGroup, String currentMessage, AgentPageContext pageContext) {
        if (currentMessage == null || currentMessage.isBlank()) {
            // 空/仅空白消息：既无分组命中，也无指代词 → 失效。
            return false;
        }
        Set<AgentToolGroup> matched = routeSelector == null
                ? Set.of()
                : routeSelector.detectGroups(pageContext, currentMessage);
        if (matched != null && !matched.isEmpty()) {
            return matched.stream().anyMatch(group -> group != null && topicGroup.equals(group.name()));
        }
        // 未命中任何分组：仅当消息含明确指代词时视为延续上一候选话题，否则按不确定（切换）失效。
        return AgentToolRouteSelector.hasReferenceCue(currentMessage);
    }

    private int countUserTurnsOrThrow(Long conversationId, Long teacherId, Long beforeOrAtMessageId) {
        LambdaQueryWrapper<AgentMessage> query = new LambdaQueryWrapper<AgentMessage>()
                .eq(AgentMessage::getConversationId, conversationId)
                .eq(AgentMessage::getTeacherId, teacherId)
                .eq(AgentMessage::getRole, ROLE_USER);
        if (beforeOrAtMessageId != null) {
            query.le(AgentMessage::getId, beforeOrAtMessageId);
        }
        Long count = messageMapper.selectCount(query);
        if (count == null || count < 1) {
            return 1;
        }
        return count > Integer.MAX_VALUE ? Integer.MAX_VALUE : count.intValue();
    }

    private static Integer positiveInt(JsonNode node) {
        if (node == null || node.isNull() || !node.isIntegralNumber() || !node.canConvertToInt()) {
            return null;
        }
        int value = node.intValue();
        return value >= 1 ? value : null;
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || !node.isTextual()) {
            return null;
        }
        String text = node.asText().trim();
        return text.isEmpty() ? null : text;
    }
}
