package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 排课保存冲突原因（响应 conflicts[].reason，仅接口使用、不落库）。
 */
public enum ScheduleConflictReason implements CodeEnum {

    CELL_OCCUPIED("该格已有排课"),
    TIME_OVERLAP("该学生同日已有时间重叠的课次"),
    TEACHER_TIME_OVERLAP("教师同日已有时间重叠的课次"),
    STUDENT_NOT_AVAILABLE("学生非在读或无该学科在读课程"),
    SUBJECT_MISMATCH("学科与当前排课学科不一致"),
    LESSON_NOT_FOUND("课次不存在"),
    LESSON_NOT_MOVABLE("课次当前状态不允许该操作"),
    LESSON_DATE_READONLY("课次所在日期只读"),
    SLOT_NOT_FOUND("时段模板不存在"),
    CROSS_MONTH_NOT_ALLOWED("跨月调课不允许，请走顺延"),
    BILLED_CANNOT_REMOVE("已计费课次不可取消，请改调课或顺延"),
    BILLED_CANNOT_CHANGE_STUDENT("已计费课次不可更换学生"),
    DEFERRED_NOT_PENDING("原记录不是顺延待排"),
    INVALID_CHANGE("变更字段缺失或非法"),
    DUPLICATE_CHANGE("同一目标重复提交");

    private final String code;
    private final String label;

    ScheduleConflictReason(String label) {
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

    public static ScheduleConflictReason of(String code) {
        if (code != null) {
            for (ScheduleConflictReason value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的冲突原因: " + code);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (ScheduleConflictReason value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
