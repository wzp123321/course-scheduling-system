package com.css.agent.action;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.entity.AgentAction;
import com.css.agent.mapper.AgentActionMapper;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.agent.vo.AgentActionResultVO;
import com.css.agent.vo.AgentActionVO;
import com.css.common.enums.SourceClient;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 动作读取/取消/覆盖与实体→VO 转换（只做状态迁移，不执行业务写）。 */
@Service
public class AgentActionService {

    private final AgentActionMapper actionMapper;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AgentActionService(AgentActionMapper actionMapper, ObjectMapper objectMapper, Clock agentClock) {
        this.actionMapper = actionMapper;
        this.objectMapper = objectMapper;
        this.clock = agentClock;
    }

    /** 归属校验 + 懒过期检查；不存在或跨教师统一 40401。 */
    public AgentAction getOwned(Long teacherId, Long actionId) {
        AgentAction action = actionId == null ? null : actionMapper.selectOne(new LambdaQueryWrapper<AgentAction>()
                .eq(AgentAction::getId, actionId)
                .eq(AgentAction::getTeacherId, teacherId));
        if (action == null) {
            throw BizException.notFound();
        }
        expireIfNeeded(action, LocalDateTime.now(clock));
        return action;
    }

    public AgentActionVO getOwnedVO(Long teacherId, Long actionId) {
        return toVO(getOwned(teacherId, actionId));
    }

    private void expireIfNeeded(AgentAction action, LocalDateTime now) {
        if (action == null || !ActionStatus.PROPOSED.name().equals(action.getStatus())
                || action.getExpiresAt() == null || now.isBefore(action.getExpiresAt())) {
            return;
        }
        int rows = actionMapper.update(null, new LambdaUpdateWrapper<AgentAction>()
                .eq(AgentAction::getId, action.getId())
                .eq(AgentAction::getTeacherId, action.getTeacherId())
                .eq(AgentAction::getStatus, ActionStatus.PROPOSED.name())
                .le(AgentAction::getExpiresAt, now)
                .set(AgentAction::getStatus, ActionStatus.EXPIRED.name()));
        if (rows == 1) {
            action.setStatus(ActionStatus.EXPIRED.name());
        } else {
            AgentAction fresh = actionMapper.selectById(action.getId());
            if (fresh != null) {
                copyStatus(fresh, action);
            }
        }
    }

    private static void copyStatus(AgentAction from, AgentAction to) {
        to.setStatus(from.getStatus());
        to.setConfirmedAt(from.getConfirmedAt());
        to.setExecutedAt(from.getExecutedAt());
        to.setErrorCode(from.getErrorCode());
        to.setErrorMessage(from.getErrorMessage());
        to.setResultJson(from.getResultJson());
    }

    public AgentActionVO cancel(Long teacherId, Long actionId) {
        return cancel(teacherId, SourceClient.SYSTEM, actionId);
    }

    /**
     * 取消：仅 PROPOSED 且未过期 → CANCELLED；重复取消幂等返回；已过期 → EXPIRED + 42406；
     * 其余终态 / GUIDE_ONLY → 42407。
     */
    public AgentActionVO cancel(Long teacherId, SourceClient source, Long actionId) {
        AgentAction action = getOwned(teacherId, actionId);
        if (ActionStatus.CANCELLED.name().equals(action.getStatus())) {
            return toVO(action);
        }
        if (ActionStatus.EXPIRED.name().equals(action.getStatus())) {
            throw BizException.of(ErrorCode.AGENT_ACTION_EXPIRED, ErrorCode.AGENT_ACTION_EXPIRED.getDefaultMessage(),
                    action);
        }
        if (!ActionStatus.PROPOSED.name().equals(action.getStatus())
                || !ActionMode.EXECUTABLE.name().equals(action.getMode())) {
            throw BizException.of(ErrorCode.AGENT_ACTION_INVALID, ErrorCode.AGENT_ACTION_INVALID.getDefaultMessage(),
                    action);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (action.getExpiresAt() != null && !now.isBefore(action.getExpiresAt())) {
            expireIfNeeded(action, now);
            throw BizException.of(ErrorCode.AGENT_ACTION_EXPIRED, ErrorCode.AGENT_ACTION_EXPIRED.getDefaultMessage(),
                    action);
        }
        int rows = actionMapper.update(null, new LambdaUpdateWrapper<AgentAction>()
                .eq(AgentAction::getId, actionId)
                .eq(AgentAction::getTeacherId, teacherId)
                .eq(AgentAction::getStatus, ActionStatus.PROPOSED.name())
                .set(AgentAction::getStatus, ActionStatus.CANCELLED.name()));
        AgentAction fresh = actionMapper.selectById(actionId);
        if (rows != 1) {
            if (fresh != null && ActionStatus.CANCELLED.name().equals(fresh.getStatus())) {
                return toVO(fresh);
            }
            if (fresh != null && ActionStatus.EXPIRED.name().equals(fresh.getStatus())) {
                throw BizException.of(ErrorCode.AGENT_ACTION_EXPIRED,
                        ErrorCode.AGENT_ACTION_EXPIRED.getDefaultMessage(), fresh);
            }
            throw BizException.of(ErrorCode.AGENT_ACTION_INVALID, ErrorCode.AGENT_ACTION_INVALID.getDefaultMessage(),
                    fresh);
        }
        return toVO(fresh);
    }

    public AgentAction latestByConversation(Long teacherId, Long conversationId) {
        List<AgentAction> list = actionMapper.selectList(new LambdaQueryWrapper<AgentAction>()
                .eq(AgentAction::getTeacherId, teacherId)
                .eq(AgentAction::getConversationId, conversationId)
                .orderByDesc(AgentAction::getId)
                .last("LIMIT 1"));
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    /** 当前会话仍 PROPOSED 的动作（先对到期项做完懒过期迁移）。 */
    public List<AgentAction> openByConversation(Long teacherId, Long conversationId, LocalDateTime now) {
        LocalDateTime effectiveNow = now == null ? LocalDateTime.now(clock) : now;
        actionMapper.update(null, new LambdaUpdateWrapper<AgentAction>()
                .eq(AgentAction::getTeacherId, teacherId)
                .eq(AgentAction::getConversationId, conversationId)
                .eq(AgentAction::getStatus, ActionStatus.PROPOSED.name())
                .le(AgentAction::getExpiresAt, effectiveNow)
                .set(AgentAction::getStatus, ActionStatus.EXPIRED.name()));
        List<AgentAction> list = actionMapper.selectList(new LambdaQueryWrapper<AgentAction>()
                .eq(AgentAction::getTeacherId, teacherId)
                .eq(AgentAction::getConversationId, conversationId)
                .eq(AgentAction::getStatus, ActionStatus.PROPOSED.name())
                .orderByDesc(AgentAction::getId));
        return list == null ? List.of() : list;
    }

    public List<AgentAction> listByRun(Long teacherId, Long runId) {
        List<AgentAction> list = actionMapper.selectList(new LambdaQueryWrapper<AgentAction>()
                .eq(AgentAction::getTeacherId, teacherId)
                .eq(AgentAction::getRunId, runId)
                .orderByAsc(AgentAction::getId));
        if (list == null) {
            return List.of();
        }
        for (AgentAction action : list) {
            expireIfNeeded(action, LocalDateTime.now(clock));
        }
        return list;
    }

    public List<AgentActionVO> listByRunVO(Long teacherId, Long runId) {
        List<AgentActionVO> out = new ArrayList<>();
        for (AgentAction action : listByRun(teacherId, runId)) {
            out.add(toVO(action));
        }
        return out;
    }

    /** 把同一会话中旧的 PROPOSED 置 SUPERSEDED（新可执行动作创建事务内调用）；不改任何业务数据。 */
    public int supersedeOpenActions(Long conversationId, Long teacherId, LocalDateTime now) {
        return actionMapper.update(null, new LambdaUpdateWrapper<AgentAction>()
                .eq(AgentAction::getConversationId, conversationId)
                .eq(AgentAction::getTeacherId, teacherId)
                .eq(AgentAction::getStatus, ActionStatus.PROPOSED.name())
                .set(AgentAction::getStatus, ActionStatus.SUPERSEDED.name()));
    }

    public AgentActionVO toVO(AgentAction action) {
        if (action == null) {
            return null;
        }
        AgentActionPreviewVO preview = readJson(action.getPreviewJson(), AgentActionPreviewVO.class);
        AgentActionResultVO result = readJson(action.getResultJson(), AgentActionResultVO.class);
        ActionKind kind = ActionKind.from(action.getKind());
        return AgentActionVO.builder()
                .id(action.getId())
                .runId(action.getRunId())
                .conversationId(action.getConversationId())
                .area(action.getArea())
                .mode(action.getMode())
                .kind(action.getKind())
                .kindLabel(kind == null ? action.getKind() : kind.title())
                .targetType(action.getTargetType())
                .targetId(action.getTargetId())
                .status(action.getStatus())
                .revision(action.getRevision())
                .impactDigest(action.getImpactDigest())
                .traceId(action.getTraceId())
                .preview(preview)
                .result(result)
                .errorCode(action.getErrorCode())
                .errorMessage(action.getErrorMessage())
                .expiresAt(ActionMode.EXECUTABLE.name().equals(action.getMode()) ? action.getExpiresAt() : null)
                .confirmedAt(action.getConfirmedAt())
                .executedAt(action.getExecutedAt())
                .createdAt(action.getCreatedAt())
                .build();
    }

    private <T> T readJson(String json, Class<T> type) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception ex) {
            return null;
        }
    }

    /** 供 Mapper/测试使用的简单统计辅助。 */
    public Map<String, Integer> countByStatus(Long teacherId, Long conversationId) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        List<AgentAction> list = actionMapper.selectList(new LambdaQueryWrapper<AgentAction>()
                .eq(AgentAction::getTeacherId, teacherId)
                .eq(AgentAction::getConversationId, conversationId));
        for (AgentAction action : list == null ? List.<AgentAction>of() : list) {
            counts.merge(action.getStatus(), 1, Integer::sum);
        }
        return counts;
    }
}
