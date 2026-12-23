package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentRunDetailVO {
    private AgentRunVO run;
    private AgentMessageVO assistantMessage;
    private List<AgentActionVO> actions;
}
