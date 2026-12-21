package com.css.common.web;

import java.util.List;
import java.util.Map;

/**
 * 业务异常：携带错误码、提示文案与可选 data（仅 40001 携带 fieldErrors）。
 */
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;
    private final transient Object data;

    public BizException(ErrorCode errorCode) {
        this(errorCode, errorCode == null ? null : errorCode.getDefaultMessage(), null);
    }

    public BizException(ErrorCode errorCode, String message) {
        this(errorCode, message, null);
    }

    public BizException(ErrorCode errorCode, String message, Object data) {
        super(message != null && !message.isBlank()
                ? message
                : (errorCode == null ? null : errorCode.getDefaultMessage()));
        this.errorCode = errorCode == null ? ErrorCode.INTERNAL_ERROR : errorCode;
        this.data = data;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Object getData() {
        return data;
    }

    public static BizException of(ErrorCode errorCode) {
        return new BizException(errorCode, errorCode.getDefaultMessage(), null);
    }

    public static BizException of(ErrorCode errorCode, String message) {
        return new BizException(errorCode, message, null);
    }

    public static BizException of(ErrorCode errorCode, String message, Object data) {
        return new BizException(errorCode, message, data);
    }

    /** 字段级参数错误：code=40001，data.fieldErrors=[{field,message}]。 */
    public static BizException param(String field, String message) {
        return fieldErrors(List.of(new FieldErrorVO(field, message)));
    }

    /** 字段级参数错误（多条）：code=40001，data.fieldErrors=[{field,message}]。 */
    public static BizException fieldErrors(List<FieldErrorVO> errors) {
        List<FieldErrorVO> list = errors == null ? List.of() : List.copyOf(errors);
        return new BizException(ErrorCode.PARAM_INVALID, ErrorCode.PARAM_INVALID.getDefaultMessage(),
                Map.of("fieldErrors", list));
    }

    public static BizException notFound() {
        return new BizException(ErrorCode.NOT_FOUND, ErrorCode.NOT_FOUND.getDefaultMessage(), null);
    }

    public static BizException notFound(String what) {
        String message = (what == null || what.isBlank())
                ? ErrorCode.NOT_FOUND.getDefaultMessage()
                : what + "不存在";
        return new BizException(ErrorCode.NOT_FOUND, message, null);
    }
}
