package com.css.agent.runtime;

/**
 * 运行状态机：只允许 RUNNING → 任一生成结束态；WAITING_CONFIRMATION 与业务终态均不可回退或转发。
 */
public final class AgentRunStateMachine {

    private AgentRunStateMachine() {
    }

    public static AgentRunStatus requireTransition(AgentRunStatus from, AgentRunStatus to) {
        if (from == null || to == null || from != AgentRunStatus.RUNNING
                || to == AgentRunStatus.RUNNING) {
            throw new IllegalStateException("illegal agent run transition: " + from + " -> " + to);
        }
        return to;
    }

    public static AgentRunStatus requireTransition(String from, String to) {
        return requireTransition(AgentRunStatus.parse(from), AgentRunStatus.parse(to));
    }
}
