package com.css.common.enums;

import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;

/**
 * 来源端（落库 operation_log.source_client；请求头 X-Source-Client 仅接受前三个）。
 * SYSTEM 仅允许服务端内部构造（定时任务等），禁止作为请求头传入。
 */
public enum SourceClient implements CodeEnum {

    WEB_ADMIN("web-admin", "Web 管理后台"),
    WEB_WORKBENCH("web-workbench", "Web 工作台"),
    MINIAPP("miniapp", "小程序"),
    SYSTEM("system", "系统任务");

    private final String code;
    private final String label;

    SourceClient(String code, String label) {
        this.code = code;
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

    /** 按 code 解析（包含 system，供内部/落库解析使用），非法抛 40001。 */
    public static SourceClient of(String code) {
        if (code != null) {
            for (SourceClient value : values()) {
                if (value.code.equals(code)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.PARAM_INVALID, "非法的来源端: " + code);
    }

    /**
     * 解析请求头 X-Source-Client：仅接受 web-admin / web-workbench / miniapp，
     * 缺失、非法或为 system 一律抛 40003。
     */
    public static SourceClient ofHeader(String header) {
        if (header != null) {
            String trimmed = header.trim();
            for (SourceClient value : values()) {
                if (value != SYSTEM && value.code.equals(trimmed)) {
                    return value;
                }
            }
        }
        throw BizException.of(ErrorCode.SOURCE_CLIENT_INVALID);
    }

    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        for (SourceClient value : values()) {
            if (value.code.equals(code)) {
                return value.label;
            }
        }
        return code;
    }
}
