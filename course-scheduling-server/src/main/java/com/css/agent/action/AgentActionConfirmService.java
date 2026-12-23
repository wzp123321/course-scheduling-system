package com.css.agent.action;

import com.css.agent.entity.AgentAction;
import com.css.agent.mapper.AgentActionMapper;
import com.css.agent.runtime.AgentRunRegistry;
import com.css.agent.vo.AgentActionVO;
import com.css.common.enums.SourceClient;
import com.css.common.security.LoginTeacher;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 动作确认入口（非事务）：归属/终态/过期/revision 预检 → 进程内动作锁 → executeLocked（事务）。
 * 业务拒绝与 STALE 在外层另事务终态化；其他异常回滚后保持 PROPOSED、返回可重试。
 */
@Service
public class AgentActionConfirmService {

    private static final Logger log = LoggerFactory.getLogger(AgentActionConfirmService.class);

    private final AgentActionService actionService;
    private final AgentActionExecutionTxService executionTxService;
    private final AgentActionTerminalService terminalService;
    private final AgentRunRegistry runRegistry;
    private final AgentActionMapper actionMapper;
    private final Clock clock;

    public AgentActionConfirmService(AgentActionService actionService,
                                     AgentActionExecutionTxService executionTxService,
                                     AgentActionTerminalService terminalService, AgentRunRegistry runRegistry,
                                     AgentActionMapper actionMapper, Clock clock) {
        this.actionService = actionService;
        this.executionTxService = executionTxService;
        this.terminalService = terminalService;
        this.runRegistry = runRegistry;
        this.actionMapper = actionMapper;
        this.clock = clock;
    }

    public AgentActionConfirmOutcome confirm(LoginTeacher teacher, SourceClient requestSource, Long actionId,
                                             String expectedRevision) {
        Long teacherId = teacher == null ? null : teacher.id();
        AgentAction action;
        try {
            action = actionService.getOwned(teacherId, actionId);
        } catch (BizException ex) {
            // 越权/不存在：不返回 data。
            throw ex;
        }
        ActionStatus status;
        try {
            status = ActionStatus.valueOf(action.getStatus());
        } catch (RuntimeException ex) {
            return AgentActionConfirmOutcome.fail(ErrorCode.AGENT_ACTION_INVALID,
                    ErrorCode.AGENT_ACTION_INVALID.getDefaultMessage(), actionService.toVO(action));
        }
        // 仅作锁外预检；最终过期判断/摘要重算/执行时间由 executeLocked 在持有全部锁后重新取时钟。
        LocalDateTime now = LocalDateTime.now(clock);
        if (status == ActionStatus.PROPOSED && !ActionMode.EXECUTABLE.name().equals(action.getMode())) {
            return AgentActionConfirmOutcome.fail(ErrorCode.AGENT_ACTION_INVALID,
                    ErrorCode.AGENT_ACTION_INVALID.getDefaultMessage(), actionService.toVO(action));
        }
        if (status == ActionStatus.EXPIRED || status == ActionStatus.CANCELLED || status == ActionStatus.SUPERSEDED
                || status == ActionStatus.GUIDE_ONLY) {
            return terminalOutcome(action, status);
        }
        if (status != ActionStatus.PROPOSED) {
            return terminalOutcome(action, status);
        }
        if (action.getExpiresAt() != null && !now.isBefore(action.getExpiresAt())) {
            AgentActionVO expired = terminalService.markExpired(actionId);
            return AgentActionConfirmOutcome.fail(ErrorCode.AGENT_ACTION_EXPIRED,
                    ErrorCode.AGENT_ACTION_EXPIRED.getDefaultMessage(), expired);
        }
        if (expectedRevision == null || !expectedRevision.equals(action.getRevision())) {
            // 旧卡/错卡：不改状态、不误标 STALE。
            return AgentActionConfirmOutcome.fail(ErrorCode.AGENT_ACTION_STALE,
                    ErrorCode.AGENT_ACTION_STALE.getDefaultMessage(), actionService.toVO(action));
        }

        ReentrantLock lock = runRegistry.actionLock(actionId);
        lock.lock();
        try {
            return executionTxService.executeLocked(teacherId, actionId, expectedRevision, now);
        } catch (ActionStaleException ex) {
            try {
                AgentActionVO stale = terminalService.markStale(actionId);
                return AgentActionConfirmOutcome.fail(ErrorCode.AGENT_ACTION_STALE,
                        ErrorCode.AGENT_ACTION_STALE.getDefaultMessage(), stale);
            } catch (RuntimeException terminalError) {
                log.warn("动作 {} STALE 终态化失败，保持可轮询", actionId, terminalError);
                return retryable(actionId);
            }
        } catch (BizException ex) {
            ErrorCode original = ex.getErrorCode() == null ? ErrorCode.INTERNAL_ERROR : ex.getErrorCode();
            try {
                AgentActionVO failed = terminalService.markFailed(actionId, original, ex.getMessage());
                return AgentActionConfirmOutcome.fail(original, ex.getMessage(), failed);
            } catch (RuntimeException terminalError) {
                log.warn("动作 {} 业务拒绝终态化失败，保持可轮询", actionId, terminalError);
                return retryable(actionId);
            }
        } catch (Exception ex) {
            // 死锁/锁等待超时/连接中断/意外运行时异常：事务已回滚，保持 PROPOSED，可重试；不写 ACTION_RESULT。
            log.warn("动作 {} 执行暂时受阻，保持 PROPOSED 可重试: {}", actionId, ex.getClass().getSimpleName());
            return retryable(actionId);
        } finally {
            lock.unlock();
        }
    }

    private AgentActionConfirmOutcome terminalOutcome(AgentAction action, ActionStatus status) {
        AgentActionVO vo = actionService.toVO(action);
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

    private AgentActionConfirmOutcome retryable(Long actionId) {
        AgentAction current = actionMapper.selectById(actionId);
        return AgentActionConfirmOutcome.fail(ErrorCode.AGENT_EXECUTION_RETRYABLE,
                ErrorCode.AGENT_EXECUTION_RETRYABLE.getDefaultMessage(), actionService.toVO(current));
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
}
