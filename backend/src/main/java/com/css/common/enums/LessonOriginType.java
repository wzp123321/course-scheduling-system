package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 课次来源类型（落库 lesson.origin_type；字典键 originType）。
 */
public enum LessonOriginType implements CodeEnum {

    NEW("新增排课"),
    RESCHEDULE("调课生成"),
    DEFER("顺延待排"),
    MAKEUP("顺延补课");

    private final String code;
    private final String label;

    LessonOriginType(String label) {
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

    public static LessonOriginType of(String code) {
        if (code != null) {
            for (LessonOriginType value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的课次来源类型: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (LessonOriginType value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
