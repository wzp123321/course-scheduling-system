package com.css.agent.action;

import com.css.common.web.ErrorCode;

/** 业务执行结果：状态映射（SUCCEEDED/PARTIAL/FAILED）+ 真实业务返回值。 */
public record ActionBusinessResult(ActionStatus status, Object value, ErrorCode errorCode, String errorMessage) {

    public static ActionBusinessResult success(Object value) {
        return new ActionBusinessResult(ActionStatus.SUCCEEDED, value, null, null);
    }

    public static ActionBusinessResult partial(Object value) {
        return new ActionBusinessResult(ActionStatus.PARTIAL, value, null, null);
    }

    public static ActionBusinessResult failed(Object value, ErrorCode errorCode, String errorMessage) {
        return new ActionBusinessResult(ActionStatus.FAILED, value, errorCode, errorMessage);
    }
}
