package com.css.agent.action;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentAction;
import com.css.agent.entity.AgentConversation;
import com.css.agent.mapper.AgentActionMapper;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.util.DateTimeUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

/** 动作创建：教师行锁事务内生成 revision/impact_digest/expires_at，并覆盖旧 PROPOSED。 */
@Service
public class AgentActionCreator {

    private final AgentActionMapper actionMapper;
    private final AgentConversationMapper conversationMapper;
    private final AgentActionRevisionService revisionService;
    private final AgentActionImpactService impactService;
    private final AgentProperties properties;
    private final TeacherWriteLock teacherWriteLock;
    private final ObjectMapper objectMapper;
    private final AgentActionService actionService;

    public AgentActionCreator(AgentActionMapper actionMapper, AgentConversationMapper conversationMapper,
                              AgentActionRevisionService revisionService, AgentActionImpactService impactService,
                              AgentProperties properties, TeacherWriteLock teacherWriteLock,
                              ObjectMapper objectMapper, AgentActionService actionService) {
        this.actionMapper = actionMapper;
        this.conversationMapper = conversationMapper;
        this.revisionService = revisionService;
        this.impactService = impactService;
        this.properties = properties;
        this.teacherWriteLock = teacherWriteLock;
        this.objectMapper = objectMapper;
        this.actionService = actionService;
    }

    @Transactional(rollbackFor = Exception.class)
    public AgentAction createExecutable(AgentToolContext ctx, ActionKind kind, Object payload,
                                        AgentActionPreviewVO preview) {
        if (kind == null || !kind.executable() || preview == null) {
            throw new IllegalArgumentException("可执行动作创建参数非法");
        }
        return create(ctx, kind, payload, preview, ActionMode.EXECUTABLE, ActionStatus.PROPOSED);
    }

    @Transactional(rollbackFor = Exception.class)
    public AgentAction createGuided(AgentToolContext ctx, ActionKind kind, Object payload,
                                    AgentActionPreviewVO preview) {
        if (kind == null || kind.executable() || preview == null) {
            throw new IllegalArgumentException("引导动作创建参数非法");
        }
        return create(ctx, kind, payload, preview, ActionMode.GUIDED, ActionStatus.GUIDE_ONLY);
    }

    private AgentAction create(AgentToolContext ctx, ActionKind kind, Object payload,
                               AgentActionPreviewVO preview, ActionMode mode, ActionStatus status) {
        Long teacherId = ctx.getTeacherId();
        teacherWriteLock.lock(teacherId);
        LocalDateTime now = ctx.getNow() == null ? DateTimeUtil.now() : ctx.getNow();
        // revision 绑定 normalizedPayload 的 canonical JSON 文本本身（不是包含转义/引号的 JSON 字符串）。
        String revision = revisionService.revision(kind, payload, properties.getToolSchemaVersion(),
                properties.getPreviewSchemaVersion());
        String digest = impactService.digest(preview);

        // 同一会话的新可执行动作覆盖旧 PROPOSED（引导动作不覆盖可执行动作）。
        if (mode == ActionMode.EXECUTABLE) {
            actionService.supersedeOpenActions(ctx.getConversationId(), teacherId, now);
        }

        AgentAction action = new AgentAction();
        action.setRunId(ctx.getRunId());
        action.setConversationId(ctx.getConversationId());
        action.setTeacherId(teacherId);
        action.setArea(ctx.getArea() == null ? null : ctx.getArea().code());
        action.setMode(mode.name());
        action.setKind(kind.code());
        action.setTargetType(preview.getTargetType());
        action.setTargetId(preview.getTargetId());
        try {
            action.setPayloadJson(objectMapper.writeValueAsString(payload));
            action.setPreviewJson(objectMapper.writeValueAsString(preview));
        } catch (Exception ex) {
            throw new IllegalStateException("动作 payload/preview 序列化失败", ex);
        }
        action.setRevision(revision);
        action.setImpactDigest(digest);
        action.setStatus(status.name());
        action.setExpiresAt(mode == ActionMode.EXECUTABLE ? now.plusSeconds(properties.getActionTtlSeconds()) : null);
        action.setConfirmedAt(null);
        action.setExecutedAt(null);
        action.setResultJson(null);
        action.setErrorCode(null);
        action.setErrorMessage(null);
        action.setTraceId(UUID.randomUUID().toString().replace("-", ""));
        action.setCreatedAt(now);
        actionMapper.insert(action);

        conversationMapper.update(null, new LambdaUpdateWrapper<AgentConversation>()
                .eq(AgentConversation::getId, ctx.getConversationId())
                .eq(AgentConversation::getTeacherId, teacherId)
                .set(AgentConversation::getUpdatedAt, now));
        return action;
    }
}
