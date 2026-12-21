package com.css.common.meta.vo;

import com.css.common.enums.CodeEnum;
import com.css.common.enums.OperationAction;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 枚举字典项：{ code, label }；
 * operationAction 项额外带 objectType；lessonStatus 的 PAUSED_PENDING 项额外带 derived=true。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record EnumItemVO(String code, String label, Boolean derived, String objectType) {

    public static EnumItemVO of(CodeEnum value) {
        return new EnumItemVO(value.getCode(), value.getLabel(), null, null);
    }

    public static EnumItemVO ofAction(OperationAction action) {
        return new EnumItemVO(action.getCode(), action.getLabel(), null, action.getObjectType().getCode());
    }

    public static EnumItemVO derived(String code, String label) {
        return new EnumItemVO(code, label, Boolean.TRUE, null);
    }
}
