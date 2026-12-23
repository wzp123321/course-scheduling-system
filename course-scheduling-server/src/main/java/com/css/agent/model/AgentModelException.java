package com.css.agent.model;

/**
 * 模型调用异常。message 只包含归一化错误类型与可选 HTTP 状态，
 * 不包含端点、密钥、请求头或模型响应正文。
 */
public class AgentModelException extends RuntimeException {

    private final AgentModelErrorKind kind;
    private final Integer httpStatus;

    public AgentModelException(AgentModelErrorKind kind) {
        this(kind, null, null);
    }

    public AgentModelException(AgentModelErrorKind kind, Integer httpStatus) {
        this(kind, httpStatus, null);
    }

    public AgentModelException(AgentModelErrorKind kind, Integer httpStatus, Throwable cause) {
        super("model call failed: " + (kind == null ? "UNKNOWN" : kind.name())
                + (httpStatus == null ? "" : " (http " + httpStatus + ")"), cause);
        this.kind = kind == null ? AgentModelErrorKind.INVALID_RESPONSE : kind;
        this.httpStatus = httpStatus;
    }

    public AgentModelErrorKind getKind() {
        return kind;
    }

    public Integer getHttpStatus() {
        return httpStatus;
    }

    /** 是否可在 maxRetries 内重试。 */
    public boolean isRetryable() {
        return kind == AgentModelErrorKind.TIMEOUT
                || kind == AgentModelErrorKind.RATE_LIMITED
                || kind == AgentModelErrorKind.SERVER_ERROR;
    }
}
