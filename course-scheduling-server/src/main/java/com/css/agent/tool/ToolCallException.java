package com.css.agent.tool;

/**
 * 工具调用被策略拒绝（未进入 handler）。
 */
public class ToolCallException extends RuntimeException {

    private final ToolErrorCode code;

    public ToolCallException(ToolErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ToolErrorCode code() {
        return code;
    }
}
