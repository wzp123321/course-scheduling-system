package com.css.agent.tool;

/**
 * 工具路由阶段（design-detail §2.2）。
 * <p>写入 {@code tool_route_json.calls[].stage}：{@code EXPANSION_1/2} 对应本次运行第 1/2 次补发；
 * {@code EXPLAIN_ONLY} 用于写操作被锁定（writeLocked）后的一次无工具解释调用。</p>
 */
public enum AgentToolRouteStage {
    /** 首轮决策：基础只读集 + 分组扩展 + 写意图门控。 */
    INITIAL,
    /** 第 1 次二阶段补发。 */
    EXPANSION_1,
    /** 第 2 次二阶段补发。 */
    EXPANSION_2,
    /** full 模式全量下发（等价 v1）。 */
    FULL,
    /** 写锁定后的无工具解释调用。 */
    EXPLAIN_ONLY
}
