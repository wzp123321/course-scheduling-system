package com.css.agent.action;

public enum ActionStatus {
    PROPOSED, SUCCEEDED, PARTIAL, FAILED, STALE, CANCELLED, EXPIRED, SUPERSEDED, GUIDE_ONLY;

    public boolean isTerminal() {
        return this != PROPOSED;
    }

    public static ActionStatus from(String value) {
        return value == null ? null : ActionStatus.valueOf(value);
    }
}
