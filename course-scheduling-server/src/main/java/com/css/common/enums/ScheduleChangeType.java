package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 排课保存变更类型（请求 changes[].type，仅接口使用、不落库）。
 */
public enum ScheduleChangeType implements CodeEnum {

    ADD("新增排课"),
    MOVE("调课"),
    REMOVE("取消排课"),
    UPDATE("修改课次"),
    DEFER_MAKEUP("顺延补课");

    private final String code;
    private final String label;

    ScheduleChangeType(String label) {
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

    public static ScheduleChangeType of(String code) {
        if (code != null) {
            for (ScheduleChangeType value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的变更类型: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (ScheduleChangeType value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
