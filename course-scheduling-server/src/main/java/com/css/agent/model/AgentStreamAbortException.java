package com.css.agent.model;

/**
 * 流式生成内部中止信号：取消、超时或运行截止等安全点触发，
 * 用于立即中断上游模型流；不属于模型服务错误，不进入重试循环。
 */
public class AgentStreamAbortException extends RuntimeException {

    public AgentStreamAbortException() {
        super("agent stream aborted", null, false, false);
    }
}
