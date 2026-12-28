package com.css.common.dict;

/** 公共数据字典白名单。固定状态/来源枚举不在其中，仍由既有 /api/meta/enums 提供。 */
public enum DictType {

    GRADE("grade", "年级"),
    ATTENDANCE_REASON("attendance_reason", "上课异常原因");

    private final String code;
    private final String label;

    DictType(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    public static DictType of(String code) {
        for (DictType type : values()) {
            if (type.code.equals(code)) {
                return type;
            }
        }
        return null;
    }
}
