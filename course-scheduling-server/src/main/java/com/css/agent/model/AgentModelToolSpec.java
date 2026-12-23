package com.css.agent.model;

import java.util.Map;

/**
 * 发给模型的工具 schema（仅服务端注册表构造，模型不能动态新增工具）。
 */
public record AgentModelToolSpec(String name, String description, Map<String, Object> parameters) {
}
