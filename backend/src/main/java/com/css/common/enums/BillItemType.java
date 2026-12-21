package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 收费单明细类型（落库 bill_item.item_type）。
 */
public enum BillItemType implements CodeEnum {

    NORMAL("正常计费"),
    PRIOR_MONTH("往月补计");

    private final String code;
    private final String label;

    BillItemType(String label) {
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

    public static BillItemType of(String code) {
        if (code != null) {
            for (BillItemType value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的明细类型: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (BillItemType value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
