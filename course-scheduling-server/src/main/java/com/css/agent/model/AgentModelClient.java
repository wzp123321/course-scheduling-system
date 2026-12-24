package com.css.agent.model;

import java.util.function.Consumer;

/**
 * 模型客户端抽象。运行循环只依赖本接口，测试使用脚本化假实现。
 */
public interface AgentModelClient {

    AgentModelResponse complete(AgentModelRequest request);

    /**
     * 流式文本回答：在模型生成文本期间回调 {@code onDelta}；默认委托非流式实现，
     * 使既有脚本化假模型与测试替身无需迁移。
     */
    default AgentModelResponse complete(AgentModelRequest request, Consumer<String> onDelta) {
        return complete(request);
    }
}
