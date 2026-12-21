package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 操作记录对象类型（落库 operation_log.object_type）。
 */
public enum OperationObjectType implements CodeEnum {

    LESSON("课次"),
    BILL("收费单"),
    REFUND("退费单"),
    REFUND_PENDING("未挂账退款"),
    STUDENT("学生");

    private final String code;
    private final String label;

    OperationObjectType(String label) {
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

    public static OperationObjectType of(String code) {
        if (code != null) {
            for (OperationObjectType value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的对象类型: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (OperationObjectType value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
