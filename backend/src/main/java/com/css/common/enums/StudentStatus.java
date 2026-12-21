package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 学生状态（落库 student.status）。
 */
public enum StudentStatus implements CodeEnum {

    ACTIVE("在读"),
    PAUSED("暂停"),
    CLOSED("结课"),
    WITHDRAWN("退课");

    private final String code;
    private final String label;

    StudentStatus(String label) {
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

    public static StudentStatus of(String code) {
        if (code != null) {
            for (StudentStatus value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的学生状态: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (StudentStatus value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
