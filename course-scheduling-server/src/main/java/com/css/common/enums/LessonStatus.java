package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 课次状态（落库 lesson.status）。
 * 暂停待排不是第 9 个落库状态：= status=PENDING 且 pausedPending=true，见 {@link LessonStatusView}。
 */
public enum LessonStatus implements CodeEnum {

    PENDING("待上课"),
    COMPLETED("已完成"),
    PARTIAL("部分上课"),
    DEFERRED_PENDING("顺延待排"),
    DEFERRED_SCHEDULED("顺延已补"),
    RESCHEDULED("调课"),
    LEAVE("请假"),
    CANCELLED("已作废");

    private final String code;
    private final String label;

    LessonStatus(String label) {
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

    /** 按 code 解析，非法抛 40001。 */
    public static LessonStatus of(String code) {
        if (code != null) {
            for (LessonStatus value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的课次状态: " + code);
    }

    /** code → 中文标签；找不到返回原 code；null 返回 null。 */
    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (LessonStatus value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
