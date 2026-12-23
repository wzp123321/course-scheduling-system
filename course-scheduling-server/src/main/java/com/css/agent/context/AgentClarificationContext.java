package com.css.agent.context;

import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ClarifyCandidateBlock;

import java.util.List;

/**
 * 上一条助手消息里保存的澄清候选上下文。
 */
public record AgentClarificationContext(String sourceTool, String queryFingerprint, List<ClarifyCandidate> candidates) {

    public AgentClarificationContext {
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
    }

    public static AgentClarificationContext empty() {
        return new AgentClarificationContext(null, null, List.of());
    }

    public boolean isEmpty() {
        return candidates.isEmpty();
    }

    public ClarifyCandidateBlock toBlock() {
        return new ClarifyCandidateBlock(sourceTool, queryFingerprint, candidates);
    }
}
