package com.css.agent.model;

/**
 * 模型 token 用量。供应商未返回时为 null；结算前由 AgentTokenEstimator 估算补齐。
 */
public record AgentModelUsage(Integer promptTokens, Integer completionTokens, Integer totalTokens) {

    public static AgentModelUsage zero() {
        return new AgentModelUsage(0, 0, 0);
    }

    public static AgentModelUsage of(int promptTokens, int completionTokens, int totalTokens) {
        return new AgentModelUsage(promptTokens, completionTokens, totalTokens);
    }

    /** 统一为非负值，并保证 total >= prompt + completion。 */
    public AgentModelUsage normalized() {
        int prompt = promptTokens == null ? 0 : Math.max(0, promptTokens);
        int completion = completionTokens == null ? 0 : Math.max(0, completionTokens);
        int computed = prompt + completion;
        int total = totalTokens == null ? computed : Math.max(0, totalTokens);
        if (total < computed) {
            total = computed;
        }
        return new AgentModelUsage(prompt, completion, total);
    }

    public AgentModelUsage plus(AgentModelUsage other) {
        AgentModelUsage a = normalized();
        AgentModelUsage b = other == null ? zero() : other.normalized();
        return new AgentModelUsage(a.promptTokens + b.promptTokens,
                a.completionTokens + b.completionTokens,
                a.totalTokens + b.totalTokens);
    }
}
