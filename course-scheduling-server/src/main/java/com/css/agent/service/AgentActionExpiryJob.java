package com.css.agent.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.action.ActionMode;
import com.css.agent.action.ActionStatus;
import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentAction;
import com.css.agent.mapper.AgentActionMapper;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.ErrorCode;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 批量把到期的 PROPOSED 动作置 EXPIRED（不写业务数据、不追加 ACTION_RESULT）。 */
@Component
public class AgentActionExpiryJob {

    private final AgentActionMapper actionMapper;
    private final AgentProperties properties;

    public AgentActionExpiryJob(AgentActionMapper actionMapper, AgentProperties properties) {
        this.actionMapper = actionMapper;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${app.agent.expiry-scan-ms:60000}")
    public void expireBatch() {
        if (!properties.isEnabled()) {
            return;
        }
        expireDue();
    }

    /** 可测试的直接入口：返回本次迁移行数。 */
    public int expireDue() {
        return actionMapper.update(null, new LambdaUpdateWrapper<AgentAction>()
                .eq(AgentAction::getStatus, ActionStatus.PROPOSED.name())
                .eq(AgentAction::getMode, ActionMode.EXECUTABLE.name())
                .le(AgentAction::getExpiresAt, DateTimeUtil.now())
                .set(AgentAction::getStatus, ActionStatus.EXPIRED.name())
                .set(AgentAction::getErrorCode, ErrorCode.AGENT_ACTION_EXPIRED.name())
                .set(AgentAction::getErrorMessage, ErrorCode.AGENT_ACTION_EXPIRED.getDefaultMessage()));
    }
}
