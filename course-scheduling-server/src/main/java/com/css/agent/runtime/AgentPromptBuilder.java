package com.css.agent.runtime;

import com.css.agent.config.AgentProperties;
import com.css.agent.context.AgentPageContext;
import com.css.agent.entity.AgentAction;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.model.AgentModelMessage;
import com.css.agent.tool.ClarifyCandidate;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 系统提示/上下文构造：模板中的变量只来自服务端；摘要、未终态动作、澄清候选、白名单页面上下文分别注入，
 * 摘要不替代动作卡，也不把前端任意文本当作系统指令。
 */
@Component
public class AgentPromptBuilder {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AgentProperties properties;
    private final ObjectMapper objectMapper;
    private final AgentHistoryAssembler historyAssembler;
    private final String systemTemplate;

    public AgentPromptBuilder(AgentProperties properties, ObjectMapper objectMapper,
                              AgentHistoryAssembler historyAssembler) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.historyAssembler = historyAssembler;
        this.systemTemplate = load("agent/system-prompt.txt");
    }

    public List<AgentModelMessage> build(AgentRunContext ctx, AgentConversation conversation,
                                         List<AgentMessage> recent, List<AgentAction> openActions,
                                         AgentPageContext pageContext) {
        String summary = conversation == null || conversation.getSummary() == null
                || conversation.getSummary().isBlank() ? "（无）" : conversation.getSummary();
        String system = systemTemplate
                .replace("{{promptVersion}}", properties.getPromptVersion())
                .replace("{{today}}", ctx == null || ctx.getToday() == null ? "" : ctx.getToday().toString())
                .replace("{{timezone}}", "Asia/Shanghai")
                .replace("{{areaLabel}}", ctx == null || ctx.getArea() == null ? "" : ctx.getArea().label())
                .replace("{{area}}", ctx == null || ctx.getArea() == null ? "" : ctx.getArea().code())
                .replace("{{summary}}", summary)
                .replace("{{pendingActions}}", pendingActionsJson(openActions).toString())
                .replace("{{candidates}}", candidatesJson(ctx == null ? null : ctx.getActiveCandidates()).toString())
                .replace("{{pageContext}}", contextJson(pageContext));

        List<AgentModelMessage> result = new ArrayList<>();
        result.add(AgentModelMessage.system(system));
        AgentHistoryAssembler.HistoryWindow window = historyAssembler.assemble(conversation, recent, openActions);
        result.addAll(window.messages());
        return result;
    }

    /** 未终态动作仅注入状态与预览摘要，不读取/注入摘要或原始 payload。 */
    private ArrayNode pendingActionsJson(List<AgentAction> openActions) {
        ArrayNode array = objectMapper.createArrayNode();
        if (openActions == null) {
            return array;
        }
        for (AgentAction action : openActions) {
            if (action == null) {
                continue;
            }
            ObjectNode node = array.addObject();
            node.put("actionId", action.getId());
            node.put("kind", action.getKind());
            node.put("status", action.getStatus());
            node.put("mode", action.getMode());
            node.put("targetType", action.getTargetType());
            if (action.getTargetId() == null) {
                node.putNull("targetId");
            } else {
                node.put("targetId", action.getTargetId());
            }
            if (action.getExpiresAt() == null) {
                node.putNull("expiresAt");
            } else {
                node.put("expiresAt", action.getExpiresAt().format(TIME_FORMAT));
            }
            JsonNode preview = null;
            if (action.getPreviewJson() != null && !action.getPreviewJson().isBlank()) {
                try {
                    preview = objectMapper.readTree(action.getPreviewJson());
                } catch (Exception ignored) {
                    preview = null;
                }
            }
            if (preview != null && preview.isObject()) {
                ObjectNode slim = objectMapper.createObjectNode();
                for (String key : List.of("title", "summary", "targetType", "targetId", "targetLabel",
                        "changes", "impacts", "warnings")) {
                    if (preview.has(key)) {
                        slim.set(key, preview.get(key));
                    }
                }
                node.set("preview", slim);
            }
        }
        return array;
    }

    private ArrayNode candidatesJson(List<ClarifyCandidate> candidates) {
        ArrayNode array = objectMapper.createArrayNode();
        if (candidates == null) {
            return array;
        }
        for (ClarifyCandidate candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            ObjectNode node = array.addObject();
            node.put("type", candidate.type());
            node.put("id", candidate.id());
            node.put("label", candidate.label());
            if (candidate.hint() == null) {
                node.putNull("hint");
            } else {
                node.put("hint", candidate.hint());
            }
        }
        return array;
    }

    private String contextJson(AgentPageContext pageContext) {
        if (pageContext == null || pageContext.isEmpty()) {
            return "{}";
        }
        try {
            return objectMapper.writeValueAsString(pageContext);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static String load(String path) {
        try {
            return new String(new ClassPathResource(path).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("缺少助手提示词资源: " + path, e);
        }
    }
}
