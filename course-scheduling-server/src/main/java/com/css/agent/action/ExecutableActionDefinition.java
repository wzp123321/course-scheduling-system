package com.css.agent.action;

import com.css.agent.policy.AgentArea;
import com.css.agent.vo.AgentActionPreviewVO;
import com.css.agent.vo.AgentActionResultVO;

import java.time.LocalDateTime;
import java.util.Set;

/** 可执行动作定义：预览与执行共用同一共享规则。 */
public interface ExecutableActionDefinition<P> {
    ActionKind kind();

    Set<AgentArea> areas();

    Class<P> payloadType();

    ActionTarget target(P payload);

    AgentActionPreviewVO preview(AgentActionPreviewContext ctx, P payload);

    /** 仅用于按当前时间解析“缺省日期”等默认值；不得读取或信任确认请求中的业务字段。 */
    default P resolveForExecution(P payload, LocalDateTime now) {
        return payload;
    }

    ActionBusinessResult execute(AgentActionExecutionContext ctx, P payload);

    AgentActionResultVO result(Object businessResult, AgentActionPreviewContext ctx, P payload);
}
