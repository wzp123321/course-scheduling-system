package com.css.agent.runtime;

/**
 * 运行（生成阶段）状态。WAITING_CONFIRMATION 是生成阶段静止态，动作确认/取消不回写 run。
 */
public enum AgentRunStatus {
    RUNNING,
    WAITING_CONFIRMATION,
    COMPLETED,
    FAILED,
    CANCELLED;

    /** 不可再发生生成阶段迁移的状态（终态 + WAITING_CONFIRMATION）。 */
    public boolean isFinished() {
        return this != RUNNING;
    }

    /** 业务终态（不含 WAITING_CONFIRMATION 这个待确认的生成静止态）。 */
    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }

    public static AgentRunStatus parse(String value) {
        if (value == null) {
            return null;
        }
        for (AgentRunStatus status : values()) {
            if (status.name().equals(value)) {
                return status;
            }
        }
        return null;
    }
}
