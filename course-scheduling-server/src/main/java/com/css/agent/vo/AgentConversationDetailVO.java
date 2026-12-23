package com.css.agent.vo;

import com.css.common.web.PageResult;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentConversationDetailVO {
    private AgentConversationVO conversation;
    private PageResult<AgentMessageVO> messages;
    private List<AgentRunVO> runs;
    private PageResult<AgentActionVO> actions;
}
