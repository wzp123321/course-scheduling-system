package com.css.agent.action;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.action.AgentActionService;
import com.css.agent.entity.AgentAction;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.mapper.AgentActionMapper;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentMessageMapper;
import com.css.agent.vo.AgentActionVO;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 非成功终态化（REQUIRES_NEW）：过期、STALE、业务拒绝 FAILED 与 ACTION_RESULT 回填。
 * 锁序：教师行锁 → 动作行 SELECT FOR UPDATE → 条件更新 PROPOSED → 插入结果消息。
 */
@Service
public class AgentActionTerminalService {

    private final AgentActionMapper actionMapper;
    private final AgentMessageMapper messageMapper;
    private final AgentConversationMapper conversationMapper;
    private final TeacherWriteLock teacherWriteLock;
    private final AgentActionService actionService;
    private final ObjectMapper objectMapper;

    public AgentActionTerminalService(AgentActionMapper actionMapper, AgentMessageMapper messageMapper,
                                      AgentConversationMapper conversationMapper, TeacherWriteLock teacherWriteLock,
                                      AgentActionService actionService, ObjectMapper objectMapper) {
        this.actionMapper = actionMapper;
        this.messageMapper = messageMapper;
        this.conversationMapper = conversationMapper;
        this.teacherWriteLock = teacherWriteLock;
        this.actionService = actionService;
        this.objectMapper = objectMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public AgentActionVO markExpired(Long actionId) {
        return finish(actionId, ActionStatus.EXPIRED, ErrorCode.AGENT_ACTION_EXPIRED.name(),
                ErrorCode.AGENT_ACTION_EXPIRED.getDefaultMessage(), false, false);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public AgentActionVO markStale(Long actionId) {
        return finish(actionId, ActionStatus.STALE, ErrorCode.AGENT_ACTION_STALE.name(),
                ErrorCode.AGENT_ACTION_STALE.getDefaultMessage(), true, true);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public AgentActionVO markFailed(Long actionId, ErrorCode errorCode, String errorMessage) {
        ErrorCode code = errorCode == null ? ErrorCode.INTERNAL_ERROR : errorCode;
        String message = errorMessage == null || errorMessage.isBlank() ? code.getDefaultMessage() : errorMessage;
        if (message.length() > 500) {
            message = message.substring(0, 500);
        }
        return finish(actionId, ActionStatus.FAILED, code.name(), message, true, true);
    }

    private AgentActionVO finish(Long actionId, ActionStatus to, String errorCode, String errorMessage,
                                 boolean confirmAndExecute, boolean insertMessage) {
        AgentAction snapshot = null;
        for (int i = 0; i < 2; i++) {
            snapshot = actionMapper.selectById(actionId);
            if (snapshot == null) {
                return null;
            }
            if (!ActionStatus.PROPOSED.name().equals(snapshot.getStatus())) {
                return actionService.toVO(snapshot);
            }
            try {
                teacherWriteLock.lock(snapshot.getTeacherId());
                break;
            } catch (RuntimeException ex) {
                if (i == 1) {
                    throw ex;
                }
            }
        }
        AgentAction locked = actionMapper.selectForUpdate(actionId);
        if (locked == null) {
            return null;
        }
        if (!ActionStatus.PROPOSED.name().equals(locked.getStatus())) {
            return actionService.toVO(locked);
        }
        LocalDateTime now = DateTimeUtil.now();
        LambdaUpdateWrapper<AgentAction> update = new LambdaUpdateWrapper<AgentAction>()
                .eq(AgentAction::getId, actionId)
                .eq(AgentAction::getTeacherId, locked.getTeacherId())
                .eq(AgentAction::getStatus, ActionStatus.PROPOSED.name())
                .set(AgentAction::getStatus, to.name())
                .set(AgentAction::getErrorCode, errorCode)
                .set(AgentAction::getErrorMessage, errorMessage);
        if (confirmAndExecute) {
            update.set(AgentAction::getConfirmedAt, now).set(AgentAction::getExecutedAt, now);
        }
        int rows = actionMapper.update(null, update);
        if (rows != 1) {
            return actionService.toVO(actionMapper.selectById(actionId));
        }
        if (insertMessage) {
            appendResultMessage(locked, to, to == ActionStatus.STALE ? "动作预览已失效，请重新发起" : errorMessage, now);
        }
        return actionService.toVO(actionMapper.selectById(actionId));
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
