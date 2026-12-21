package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 少上折价状态（落库 lesson.deduction_state；null 表示无折价）。
 */
public enum DeductionState implements CodeEnum {

    PENDING("待入账"),
    BILLED("已入账账单"),
    UNBILLED_REFUND("已转未挂账退款");

    private final String code;
    private final String label;

    DeductionState(String label) {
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

    public static DeductionState of(String code) {
        if (code != null) {
            for (DeductionState value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的折价状态: " + code);
    }

    /** code → 标签；null 或找不到返回 null（无折价展示为空）。 */
    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (DeductionState value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
