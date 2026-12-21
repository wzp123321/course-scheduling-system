package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 未挂账退款状态（落库 refund_pending.status）。
 */
public enum RefundPendingStatus implements CodeEnum {

    PENDING("待处理"),
    PROCESSED("已处理");

    private final String code;
    private final String label;

    RefundPendingStatus(String label) {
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

    public static RefundPendingStatus of(String code) {
        if (code != null) {
            for (RefundPendingStatus value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的未挂账退款状态: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (RefundPendingStatus value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
