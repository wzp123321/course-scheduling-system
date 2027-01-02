package com.css.agent.action;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.entity.AgentAction;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.mapper.AgentActionMapper;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.policy.AgentArea;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.agent.vo.AgentActionResultVO;
import com.css.agent.vo.AgentActionVO;
import com.css.common.enums.SourceClient;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.security.SourceClientContext;
import com.css.common.trace.TraceContext;
import com.css.common.web.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 确认执行事务体（REQUIRED）：教师锁 → 动作行锁 → 重算 impact digest → 执行原业务 Service
 * → 条件终态化 + ACTION_RESULT 消息 + touch 会话，同一事务提交/回滚。
 * 业务拒绝与 ActionStale 由 confirm 外层捕获后另事务终态化。
 */
@Service
public class AgentActionExecutionTxService {

    private final AgentActionMapper actionMapper;
    private final AgentConversationMapper conversationMapper;
    private final AgentMessageMapper messageMapper;
    private final AgentActionRegistry registry;
    private final AgentActionImpactRecomputer recomputer;
    private final AgentActionImpactService impactService;
    private final AgentActionService actionService;
    private final TeacherWriteLock teacherWriteLock;
    private final ObjectMapper objectMapper;
    private final AgentActionSharedRowLockService sharedRowLockService;
    private final Clock clock;

    public AgentActionExecutionTxService(AgentActionMapper actionMapper, AgentConversationMapper conversationMapper,
                                         AgentMessageMapper messageMapper, AgentActionRegistry registry,
                                         AgentActionImpactRecomputer recomputer, AgentActionImpactService impactService,
                                         AgentActionService actionService, TeacherWriteLock teacherWriteLock,
                                         ObjectMapper objectMapper,
                                         AgentActionSharedRowLockService sharedRowLockService, Clock clock) {
        this.actionMapper = actionMapper;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.registry = registry;
        this.recomputer = recomputer;
        this.impactService = impactService;
        this.actionService = actionService;
        this.teacherWriteLock = teacherWriteLock;
        this.objectMapper = objectMapper;
        this.sharedRowLockService = sharedRowLockService;
        this.clock = clock;
    }

    @SuppressWarnings("unchecked")
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public AgentActionConfirmOutcome executeLocked(Long teacherId, Long actionId, String expectedRevision,
                                                   LocalDateTime precheckNow) {
        teacherWriteLock.lock(teacherId);
        AgentAction action = actionMapper.selectForUpdate(actionId);
        if (action == null || !teacherId.equals(action.getTeacherId())) {
            throw com.css.common.web.BizException.notFound();
        }
        if (!ActionStatus.PROPOSED.name().equals(action.getStatus())) {
            return terminalOutcome(action);
        }
        if (!ActionMode.EXECUTABLE.name().equals(action.getMode())) {
            return terminalOutcome(action);
        }

        ActionKind kind = ActionKind.from(action.getKind());
        if (kind == null) {
            throw new IllegalStateException("未知动作 kind: " + action.getKind());
        }
        ExecutableActionDefinition<Object> definition = (ExecutableActionDefinition<Object>) registry.require(kind);
        Object payload;
        try {
            payload = objectMapper.readValue(action.getPayloadJson(), definition.payloadType());
        } catch (Exception ex) {
            throw new IllegalStateException("动作 payload 无法解析", ex);
        }

        // 预览/摘要读取的共享学生数据可能在等教师锁或动作锁期间被其他教师改写。
        // 在重算前按 ID 升序取得这些行的 FOR UPDATE；这些锁一直持有到本事务提交/回滚。
        sharedRowLockService.lockSharedStudentRows(action, payload);

        // 外层预检的 precheckNow 可能早于抢锁（等锁跨过期时刻或跨午夜），不能作为锁内事实。
        // 所有业务行锁到位后，重新读取服务端当前时间，统一用于过期判定/重算/解析与执行上下文。
        LocalDateTime lockedNow = LocalDateTime.now(clock);
        if (action.getExpiresAt() != null && !lockedNow.isBefore(action.getExpiresAt())) {
            int rows = actionMapper.update(null, new LambdaUpdateWrapper<AgentAction>()
                    .eq(AgentAction::getId, actionId)
                    .eq(AgentAction::getTeacherId, teacherId)
                    .eq(AgentAction::getStatus, ActionStatus.PROPOSED.name())
                    .set(AgentAction::getStatus, ActionStatus.EXPIRED.name())
                    .set(AgentAction::getErrorCode, ErrorCode.AGENT_ACTION_EXPIRED.name())
                    .set(AgentAction::getErrorMessage, ErrorCode.AGENT_ACTION_EXPIRED.getDefaultMessage()));
            AgentAction fresh = actionMapper.selectById(actionId);
            return AgentActionConfirmOutcome.fail(ErrorCode.AGENT_ACTION_EXPIRED,
                    ErrorCode.AGENT_ACTION_EXPIRED.getDefaultMessage(), actionService.toVO(fresh));
        }
        if (expectedRevision == null || !expectedRevision.equals(action.getRevision())) {
            return AgentActionConfirmOutcome.fail(ErrorCode.AGENT_ACTION_STALE,
                    ErrorCode.AGENT_ACTION_STALE.getDefaultMessage(), actionService.toVO(action));
        }

        // 当前数据库状态 + 同一 payload / 规则 / 当前时间重算，不读旧 preview。
        AgentActionPreviewVO recomputed = recomputer.recompute(action, lockedNow);
        String digest = impactService.digest(recomputed);
        if (!digest.equals(action.getImpactDigest())) {
            throw new ActionStaleException("动作影响摘要已变化");
        }

        Object resolved = definition.resolveForExecution(payload, lockedNow);
        AgentArea area = AgentArea.fromCode(action.getArea());
        SourceClient source = area == AgentArea.WORKBENCH ? SourceClient.WEB_WORKBENCH : SourceClient.WEB_ADMIN;
        AgentActionExecutionContext ectx = AgentActionExecutionContext.builder()
                .actionId(action.getId()).runId(action.getRunId()).conversationId(action.getConversationId())
                .teacherId(action.getTeacherId()).area(area).source(source).now(lockedNow).traceId(action.getTraceId())
                .build();

        String previousTrace = TraceContext.get();
        SourceClient previousSource = SourceClientContext.get();
        ActionBusinessResult br;
        TraceContext.set(action.getTraceId());
        SourceClientContext.set(source);
        try {
            br = definition.execute(ectx, resolved);
        } finally {
            TraceContext.set(previousTrace);
            SourceClientContext.set(previousSource);
        }
        if (br == null || br.status() == null) {
            throw new IllegalStateException("动作定义未返回业务结果");
        }
        ActionStatus status = br.status();
        if (status != ActionStatus.SUCCEEDED && status != ActionStatus.PARTIAL && status != ActionStatus.FAILED) {
            throw new IllegalStateException("非法的动作业务结果状态: " + status);
        }
        return finishExecution(teacherId, actionId, action, area, status, br, definition, resolved);
    }

    private AgentActionConfirmOutcome finishExecution(Long teacherId, Long actionId, AgentAction action,
                                                      AgentArea area, ActionStatus status,
                                                      ActionBusinessResult br,
                                                      ExecutableActionDefinition<Object> definition,
                                                      Object resolved) {
        // 结果/确认时间同样在锁内读取；执行完成后取最新服务端时间，不使用锁前值。
        LocalDateTime resultAt = LocalDateTime.now(clock);
        AgentActionPreviewContext previewCtx = AgentActionPreviewContext.builder()
                .teacherId(action.getTeacherId()).area(area).now(resultAt).today(resultAt.toLocalDate())
                .runId(action.getRunId()).conversationId(action.getConversationId()).build();
        AgentActionResultVO resultVO = definition.result(br.value(), previewCtx, resolved);
        String resultJson;
        try {
            resultJson = objectMapper.writeValueAsString(resultVO);
        } catch (Exception ex) {
            throw new IllegalStateException("动作结果序列化失败", ex);
        }
        String errorCode = status == ActionStatus.FAILED
                ? (br.errorCode() == null ? ErrorCode.AGENT_ACTION_INVALID : br.errorCode()).name() : null;
        String errorMessage = status == ActionStatus.FAILED
                ? (br.errorMessage() == null || br.errorMessage().isBlank()
                ? ErrorCode.AGENT_ACTION_INVALID.getDefaultMessage() : br.errorMessage()) : null;
        if (errorMessage != null && errorMessage.length() > 500) {
            errorMessage = errorMessage.substring(0, 500);
        }
        int rows = actionMapper.update(null, new LambdaUpdateWrapper<AgentAction>()
                .eq(AgentAction::getId, actionId)
                .eq(AgentAction::getTeacherId, teacherId)
                .eq(AgentAction::getStatus, ActionStatus.PROPOSED.name())
                .set(AgentAction::getStatus, status.name())
                .set(AgentAction::getResultJson, resultJson)
                .set(AgentAction::getErrorCode, errorCode)
                .set(AgentAction::getErrorMessage, errorMessage)
                .set(AgentAction::getConfirmedAt, resultAt)
                .set(AgentAction::getExecutedAt, resultAt));
        if (rows != 1) {
            // 与动作行锁/条件更新冲突：整个业务事务回滚，外层按可重试处理。
            throw new IllegalStateException("动作状态已变化，执行回滚");
        }
        appendResultMessage(action, status, resultVO == null ? "" : resultVO.getSummary(), resultAt);
        AgentActionVO fresh = actionService.toVO(actionMapper.selectById(actionId));
        if (status == ActionStatus.FAILED) {
            ErrorCode code = br.errorCode() == null ? ErrorCode.AGENT_ACTION_INVALID : br.errorCode();
            return AgentActionConfirmOutcome.fail(code, errorMessage, fresh);
        }
        return AgentActionConfirmOutcome.ok(fresh);
    }

    private AgentActionConfirmOutcome terminalOutcome(AgentAction action) {
        AgentActionVO vo = actionService.toVO(action);
        ActionStatus status;
        try {
            status = ActionStatus.valueOf(action.getStatus());
        } catch (RuntimeException ex) {
            return AgentActionConfirmOutcome.fail(ErrorCode.AGENT_ACTION_INVALID, "当前动作状态不允许该操作", vo);
        }
        return switch (status) {
            case SUCCEEDED, PARTIAL -> AgentActionConfirmOutcome.ok(vo);
            case FAILED -> {
                ErrorCode code = parseCode(action.getErrorCode(), ErrorCode.AGENT_ACTION_INVALID);
                yield AgentActionConfirmOutcome.fail(code, action.getErrorMessage() == null
                        ? code.getDefaultMessage() : action.getErrorMessage(), vo);
            }
            case STALE -> AgentActionConfirmOutcome.fail(ErrorCode.AGENT_ACTION_STALE,
                    action.getErrorMessage() == null ? ErrorCode.AGENT_ACTION_STALE.getDefaultMessage()
                            : action.getErrorMessage(), vo);
            case EXPIRED -> AgentActionConfirmOutcome.fail(ErrorCode.AGENT_ACTION_EXPIRED,
                    action.getErrorMessage() == null ? ErrorCode.AGENT_ACTION_EXPIRED.getDefaultMessage()
                            : action.getErrorMessage(), vo);
            default -> AgentActionConfirmOutcome.fail(ErrorCode.AGENT_ACTION_INVALID,
                    ErrorCode.AGENT_ACTION_INVALID.getDefaultMessage(), vo);
        };
    }

    private static ErrorCode parseCode(String name, ErrorCode fallback) {
        if (name == null) {
            return fallback;
        }
        try {
            return ErrorCode.valueOf(name);
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }

    private void appendResultMessage(AgentAction action, ActionStatus status, String content, LocalDateTime now) {
        AgentMessage message = new AgentMessage();
        message.setConversationId(action.getConversationId());
        message.setRunId(action.getRunId());
        message.setTeacherId(action.getTeacherId());
        message.setRole("ACTION_RESULT");
        message.setContent(content == null ? "" : content);
        message.setActionId(action.getId());
        message.setCreatedAt(now);
        try {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("actionId", action.getId());
            meta.put("status", status.name());
            message.setMetaJson(objectMapper.writeValueAsString(meta));
        } catch (Exception ex) {
            message.setMetaJson("{\"actionId\":" + action.getId() + ",\"status\":\"" + status.name() + "\"}");
        }
        messageMapper.insert(message);
        conversationMapper.update(null, new LambdaUpdateWrapper<AgentConversation>()
                .eq(AgentConversation::getId, action.getConversationId())
                .eq(AgentConversation::getTeacherId, action.getTeacherId())
                .set(AgentConversation::getUpdatedAt, now));
    }
}
