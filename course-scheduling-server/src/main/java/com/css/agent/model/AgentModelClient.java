package com.css.agent.model;

/**
 * 模型客户端抽象。运行循环只依赖本接口，测试使用脚本化假实现。
 */
public interface AgentModelClient {

    AgentModelResponse complete(AgentModelRequest request);
}
