package com.css.agent.action;

/** 清理后仍保留的最小审计目标引用。 */
public record ActionTarget(String targetType, Long targetId) {
}
