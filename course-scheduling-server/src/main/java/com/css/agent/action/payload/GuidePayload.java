package com.css.agent.action.payload;

/** 引导动作的最小审计载荷（真实展示以 preview.guide 为准）。 */
public record GuidePayload(String intent, java.util.Map<String, Object> params, java.util.List<Long> objectIds,
                           String summary) {
}
