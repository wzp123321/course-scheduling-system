package com.css.agent.tool;

/**
 * 工具路由模式（绑定 {@code app.agent.tool-routing-mode} / {@code APP_AGENT_TOOL_ROUTING_MODE}）。
 * <p>Spring Boot 宽松绑定对枚举大小写不敏感（{@code selective}/{@code full} 均可）；
 * 非法值在启动绑定阶段失败（fail-fast，与既有属性校验口径一致）。</p>
 */
public enum AgentToolRouteMode {
    /** 按需下发：基础只读集 + 分组扩展 + 写意图门控，并按配置上限触发二阶段补发。 */
    SELECTIVE,
    /** 全量下发：恢复 v1 行为，下发当前区域全部工具，不做写意图门控与补发。 */
    FULL
}
