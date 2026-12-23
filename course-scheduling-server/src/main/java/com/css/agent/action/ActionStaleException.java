package com.css.agent.action;

/** 当前数据库状态重算后的 impact digest 与创建时不一致：事务回滚后另事务置 STALE。 */
public class ActionStaleException extends RuntimeException {
    public ActionStaleException(String message) {
        super(message);
    }
}
