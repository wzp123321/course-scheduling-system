package com.css.agent.tool;

/**
 * 工具调用错误码（结构化回给模型；不写入业务表）。
 */
public enum ToolErrorCode {
    UNKNOWN_TOOL,
    TOOL_NOT_ALLOWED,
    INVALID_ARGUMENTS,
    CANDIDATE_NOT_ALLOWED,
    OBJECT_NOT_FOUND,
    BUSINESS_REJECTED,
    RESULT_TOO_LARGE,
    SENSITIVE_NOT_REQUESTED,
    INTERNAL
}
