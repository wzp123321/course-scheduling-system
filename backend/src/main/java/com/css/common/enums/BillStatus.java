package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 收费单状态（落库 bill.status）。
 */
public enum BillStatus implements CodeEnum {

    UNPAID("未收"),
    PAID("已收"),
    CANCELLED("已取消");

    private final String code;
    private final String label;

    BillStatus(String label) {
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

    public static BillStatus of(String code) {
        if (code != null) {
            for (BillStatus value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的收费单状态: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (BillStatus value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
