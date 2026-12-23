package com.css.agent.model;

/**
 * 归一化的模型调用错误类型。对外只暴露该分类与 HTTP 状态（可选），
 * 绝不携带请求头、Authorization、API key 或供应商响应正文。
 */
public enum AgentModelErrorKind {
    /** 请求超时（连接/读取/总时限）。 */
    TIMEOUT,
    /** HTTP 429。 */
    RATE_LIMITED,
    /** HTTP 5xx。 */
    SERVER_ERROR,
    /** 非 429 的 4xx。 */
    CLIENT_ERROR,
    /** 网络错误（非超时）。 */
    NETWORK_ERROR,
    /** HTTP 200 但响应为空/非法 JSON/非法 tool_calls。 */
    INVALID_RESPONSE,
    /** 本地模型配置缺失或端点不在白名单。 */
    CONFIG_ERROR,
    /** 熔断器打开或半开探测名额被占用。 */
    CIRCUIT_OPEN
}
