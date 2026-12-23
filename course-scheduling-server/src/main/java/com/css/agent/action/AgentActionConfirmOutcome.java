package com.css.agent.action;

import com.css.agent.vo.AgentActionVO;
import com.css.common.web.ErrorCode;
import lombok.AllArgsConstructor;
import lombok.Data;

/** 动作确认结果：controller 据此组装 ApiResponse.ok/fail；失败时 data 仍返回最新动作。 */
@Data
@AllArgsConstructor
public class AgentActionConfirmOutcome {
    private boolean success;
    private ErrorCode errorCode;
    private String message;
    private AgentActionVO action;

    public static AgentActionConfirmOutcome ok(AgentActionVO action) {
        return new AgentActionConfirmOutcome(true, null, null, action);
    }

    public static AgentActionConfirmOutcome fail(ErrorCode errorCode, String message, AgentActionVO action) {
        return new AgentActionConfirmOutcome(false, errorCode, message, action);
    }
}
