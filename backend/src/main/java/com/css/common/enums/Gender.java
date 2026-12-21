package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 性别（落库 student.gender；不填存空串，不属于枚举 code）。
 */
public enum Gender implements CodeEnum {

    MALE("男"),
    FEMALE("女"),
    UNKNOWN("未知");

    private final String code;
    private final String label;

    Gender(String label) {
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

    public static Gender of(String code) {
        if (code != null) {
            for (Gender value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的性别: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (Gender value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
