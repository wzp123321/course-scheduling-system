package com.css.agent.action;

import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentAction;
import com.css.agent.policy.AgentArea;
import com.css.agent.vo.AgentActionPreviewVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/** 按当前数据库状态 + 同一 payload / 规则 / 当前时间重新生成 preview；只读、不信任旧 preview。 */
@Component
public class AgentActionImpactRecomputer {

    private final AgentActionRegistry registry;
    private final ObjectMapper objectMapper;

    public AgentActionImpactRecomputer(AgentActionRegistry registry, ObjectMapper objectMapper) {
        this.registry = registry;
        this.objectMapper = objectMapper;
    }

    @SuppressWarnings("unchecked")
    public AgentActionPreviewVO recompute(AgentAction action, LocalDateTime now) {
        ActionKind kind = ActionKind.from(action.getKind());
        if (kind == null || !kind.executable()) {
            throw new IllegalArgumentException("动作不是可执行动作: " + action.getKind());
        }
        ExecutableActionDefinition<Object> definition =
                (ExecutableActionDefinition<Object>) registry.require(kind);
        Object payload;
        try {
            payload = objectMapper.readValue(action.getPayloadJson(), definition.payloadType());
        } catch (Exception ex) {
            throw new IllegalStateException("动作 payload 无法解析", ex);
        }
        LocalDateTime effectiveNow = now == null ? com.css.common.util.DateTimeUtil.now() : now;
        Object resolved = definition.resolveForExecution(payload, effectiveNow);
        AgentActionPreviewContext ctx = AgentActionPreviewContext.builder()
                .teacherId(action.getTeacherId())
                .area(AgentArea.fromCode(action.getArea()))
                .now(effectiveNow)
                .today(effectiveNow.toLocalDate())
                .runId(action.getRunId())
                .conversationId(action.getConversationId())
                .build();
        return definition.preview(ctx, resolved);
    }
}
