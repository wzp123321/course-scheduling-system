package com.css.agent.tool;

/**
 * 结构化工具错误：只含错误码和面向模型/教师的安全消息。
 */
public record ToolError(ToolErrorCode code, String message) {
}
