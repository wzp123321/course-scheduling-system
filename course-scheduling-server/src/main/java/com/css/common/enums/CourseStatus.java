package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 课程状态（落库 course.status）。
 */
public enum CourseStatus implements CodeEnum {

    ACTIVE("在读"),
    CLOSED("结课");

    private final String code;
    private final String label;

    CourseStatus(String label) {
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

    public static CourseStatus of(String code) {
        if (code != null) {
            for (CourseStatus value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的课程状态: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (CourseStatus value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
