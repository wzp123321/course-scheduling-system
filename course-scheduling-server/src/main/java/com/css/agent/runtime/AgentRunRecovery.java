package com.css.agent.runtime;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentRunMapper;
import com.css.common.web.ErrorCode;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 启动恢复：把遗留 RUNNING 标为 FAILED(AGENT_RUN_INTERRUPTED)、清零 reserved_tokens 并追加 run.failed；
 * 不重放模型、不撤销/修改任何 agent_action，也不回滚业务数据。
 */
@Component
public class AgentRunRecovery {

    private final AgentRunMapper runMapper;
    private final AgentRunTerminalizer terminalizer;

    public AgentRunRecovery(AgentRunMapper runMapper, AgentRunTerminalizer terminalizer) {
        this.runMapper = runMapper;
        this.terminalizer = terminalizer;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        failInterruptedRuns();
    }

    /** 返回实际被恢复为 FAILED 的 run 数；并发已结束的 run 会被终态条件跳过。 */
    public int failInterruptedRuns() {
        List<AgentRun> runs = runMapper.selectList(new LambdaQueryWrapper<AgentRun>()
                .eq(AgentRun::getStatus, AgentRunStatus.RUNNING.name()));
        int recovered = 0;
        if (runs == null) {
            return 0;
        }
        for (AgentRun run : runs) {
            if (terminalizer.fail(run.getId(), ErrorCode.AGENT_RUN_INTERRUPTED,
                    "助手运行因服务重启中断，请重新发送消息")) {
                recovered++;
            }
        }
        return recovered;
    }
}
