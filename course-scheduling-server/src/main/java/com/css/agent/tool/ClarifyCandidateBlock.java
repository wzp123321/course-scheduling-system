package com.css.agent.tool;

import java.util.List;

/**
 * 工具结果附带的澄清候选块（写入助手消息 meta_json.clarification）。
 */
public record ClarifyCandidateBlock(String sourceTool, String queryFingerprint, List<ClarifyCandidate> candidates) {

    public ClarifyCandidateBlock {
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
    }
}
