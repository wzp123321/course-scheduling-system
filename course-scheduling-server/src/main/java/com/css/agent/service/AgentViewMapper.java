package com.css.agent.service;

import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.entity.AgentRun;
import com.css.agent.vo.AgentConversationSummaryVO;
import com.css.agent.vo.AgentConversationVO;
import com.css.agent.vo.AgentMessageVO;
import com.css.agent.vo.AgentRunRouteSummaryVO;
import com.css.agent.vo.AgentRunVO;
import com.css.agent.vo.AgentUsageVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 实体 → 响应 VO 的纯转换。不返回摘要、原始 context、clientRequestId 或提示正文。
 */
@Component
public class AgentViewMapper {

    private final ObjectMapper objectMapper;

    public AgentViewMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public AgentUsageVO usage(AgentRun run) {
        return new AgentUsageVO(intValue(run.getPromptTokens()), intValue(run.getCompletionTokens()),
                intValue(run.getTotalTokens()), intValue(run.getModelCalls()));
    }

    public AgentRunVO runVO(AgentRun run) {
        if (run == null) {
            return null;
        }
        return AgentRunVO.builder()
                .id(run.getId())
                .conversationId(run.getConversationId())
                .area(run.getArea())
                .status(run.getStatus())
                .model(run.getModel())
                .promptVersion(run.getPromptVersion())
                .toolSchemaVersion(run.getToolSchemaVersion())
                .usage(usage(run))
                .route(routeSummary(run.getToolRouteJson()))
                .stepCount(intValue(run.getStepCount()))
                .cancelRequested(Boolean.TRUE.equals(run.getCancelRequested()))
                .errorCode(run.getErrorCode())
                .errorMessage(run.getErrorMessage())
                .finalMessageId(run.getFinalMessageId())
                .startedAt(run.getStartedAt())
                .finishedAt(run.getFinishedAt())
                .createdAt(run.getCreatedAt())
                .build();
    }

    public AgentMessageVO messageVO(AgentMessage message) {
        if (message == null) {
            return null;
        }
        JsonNode meta = null;
        if (message.getMetaJson() != null && !message.getMetaJson().isBlank()) {
            try {
                meta = objectMapper.readTree(message.getMetaJson());
            } catch (Exception e) {
                meta = null;
            }
        }
        return AgentMessageVO.builder()
                .id(message.getId())
                .conversationId(message.getConversationId())
                .runId(message.getRunId())
                .role(message.getRole())
                .content(message.getContent() == null ? "" : message.getContent())
                .meta(meta)
                .actionId(message.getActionId())
                .createdAt(message.getCreatedAt())
                .build();
    }

    public AgentConversationSummaryVO summaryVO(AgentConversation conversation) {
        return AgentConversationSummaryVO.builder()
                .id(conversation.getId())
                .area(conversation.getArea())
                .title(conversation.getTitle())
                .createdAt(conversation.getCreatedAt())
                .updatedAt(conversation.getUpdatedAt())
                .build();
    }

    public AgentConversationVO conversationVO(AgentConversation conversation) {
        return AgentConversationVO.builder()
                .id(conversation.getId())
                .area(conversation.getArea())
                .title(conversation.getTitle())
                .createdAt(conversation.getCreatedAt())
                .updatedAt(conversation.getUpdatedAt())
                .build();
    }

    private static int intValue(Integer value) {
        return value == null ? 0 : value;
    }

    /**
     * 从既有 tool_route_json 的 calls[].stage 派生路由摘要：阶段按出现顺序去重，补发次数按 EXPANSION_* 阶段计数。
     * 记录为空或不可解析时返回空摘要（阶段为空、补发 0），不抛错。
     */
    private AgentRunRouteSummaryVO routeSummary(String toolRouteJson) {
        List<String> stages = new ArrayList<>();
        int expansionCount = 0;
        if (toolRouteJson != null && !toolRouteJson.isBlank()) {
            try {
                JsonNode calls = objectMapper.readTree(toolRouteJson).path("calls");
                if (calls.isArray()) {
                    for (JsonNode call : calls) {
                        String stage = call.path("stage").asText("");
                        if (stage.isBlank()) {
                            continue;
                        }
                        if (!stages.contains(stage)) {
                            stages.add(stage);
                        }
                        if (stage.startsWith("EXPANSION_")) {
                            expansionCount++;
                        }
                    }
                } else {
                    stages.clear();
                }
            } catch (Exception e) {
                stages = new ArrayList<>();
                expansionCount = 0;
            }
        }
        return new AgentRunRouteSummaryVO(stages, expansionCount);
    }
}
