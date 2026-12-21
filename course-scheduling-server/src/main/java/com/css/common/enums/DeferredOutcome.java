package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 排课保存响应 deferredSummary.items[].outcome（仅响应使用、不落库）。
 */
public enum DeferredOutcome implements CodeEnum {

    PLACED("本次补课"),
    CONFLICT("落点冲突未补"),
    NOT_PLACED("本次未排入");

    private final String code;
    private final String label;

    DeferredOutcome(String label) {
        this.code = name();
        this.label = label;
    }

    @Override
    public String getCode() {
        return code;
    }

    @Override
    public String getLabel() {
        return label;
    }

    public static DeferredOutcome of(String code) {
        if (code != null) {
            for (DeferredOutcome value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的顺延处理结果: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (DeferredOutcome value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
