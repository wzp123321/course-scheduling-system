package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 退费单状态（落库 refund.status）。
 */
public enum RefundStatus implements CodeEnum {

    PENDING_REFUND("待退"),
    REFUNDED("已退");

    private final String code;
    private final String label;

    RefundStatus(String label) {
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

    public static RefundStatus of(String code) {
        if (code != null) {
            for (RefundStatus value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的退费单状态: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (RefundStatus value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
