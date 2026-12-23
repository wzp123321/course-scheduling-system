package com.css.agent.service;

import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.entity.AgentRun;
import com.css.agent.vo.AgentConversationSummaryVO;
import com.css.agent.vo.AgentConversationVO;
import com.css.agent.vo.AgentMessageVO;
import com.css.agent.vo.AgentRunVO;
import com.css.agent.vo.AgentUsageVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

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
}
