package com.css.agent.context;

import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ClarifyCandidateBlock;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 上一条助手消息里保存的澄清候选上下文及其生命周期字段（design-detail §5.1）。
 * <p>{@code createdAt/turnIndex/topicGroup} 仅用于加载侧有效性判定；{@link #toBlock()} 输出结构保持不变，
 * 不把生命周期字段送入模型提示。</p>
 */
public record AgentClarificationContext(String sourceTool, String queryFingerprint, List<ClarifyCandidate> candidates,
                                        LocalDateTime createdAt, Integer turnIndex, String topicGroup) {

    public AgentClarificationContext {
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
    }

    /** 无生命周期字段的旧三字段构造（仅供测试 / 非加载路径使用，加载路径不采用）。 */
    public AgentClarificationContext(String sourceTool, String queryFingerprint, List<ClarifyCandidate> candidates) {
        this(sourceTool, queryFingerprint, candidates, null, null, null);
    }

    /** 显式标记无生命周期字段的上下文（测试用）。 */
    public static AgentClarificationContext withoutLifecycle(String sourceTool, String queryFingerprint,
                                                             List<ClarifyCandidate> candidates) {
        return new AgentClarificationContext(sourceTool, queryFingerprint, candidates, null, null, null);
    }

    public static AgentClarificationContext empty() {
        return new AgentClarificationContext(null, null, List.of(), null, null, null);
    }

    public boolean isEmpty() {
        return candidates.isEmpty();
    }

    /** 送入模型的澄清块：仅 sourceTool / queryFingerprint / candidates，结构与旧版一致。 */
    public ClarifyCandidateBlock toBlock() {
        return new ClarifyCandidateBlock(sourceTool, queryFingerprint, candidates);
    }
}
