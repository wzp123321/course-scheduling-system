package com.css.agent.tool;

import java.util.List;

/**
 * 工具提供者：只读与行动作/引导 Provider 均实现本接口，由注册表统一收集。
 */
public interface AgentToolProvider {

    List<AgentTool> tools();
}
