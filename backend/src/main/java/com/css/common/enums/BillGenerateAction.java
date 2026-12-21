package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 排课保存响应 bills[].action（仅响应使用、不落库）。
 */
public enum BillGenerateAction implements CodeEnum {

    CREATED("新建收费单"),
    UPDATED("并入重算"),
    REVIVED("复活重算"),
    SKIPPED_PAID("已收跳过");

    private final String code;
    private final String label;

    BillGenerateAction(String label) {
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

    public static BillGenerateAction of(String code) {
        if (code != null) {
            for (BillGenerateAction value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的出账动作: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (BillGenerateAction value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
