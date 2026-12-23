package com.css.agent.config;

/**
 * 助手可用性判定（纯本地，不发起网络调用）。只返回安全原因 code，不暴露密钥或完整 URL。
 */
public class AgentAvailability {

    private final AgentProperties properties;

    public AgentAvailability(AgentProperties properties) {
        this.properties = properties;
    }

    /** 功能开关原始值。 */
    public boolean enabled() {
        return properties.isEnabled();
    }

    /** 端点/密钥/模型/白名单校验通过。 */
    public boolean modelConfigured() {
        return properties.isModelConfigured();
    }

    /** 两者同时成立才可运行。 */
    public boolean available() {
        return enabled() && modelConfigured();
    }

    /** null 表示可用；否则为 DISABLED_BY_CONFIG / MODEL_CONFIG_INCOMPLETE / ENDPOINT_NOT_ALLOWED。 */
    public String disabledReason() {
        if (!enabled()) {
            return AgentProperties.REASON_DISABLED;
        }
        return properties.modelConfigIssue();
    }
}
