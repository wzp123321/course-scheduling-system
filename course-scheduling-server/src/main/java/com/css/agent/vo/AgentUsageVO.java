package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AgentUsageVO {
    private int promptTokens;
    private int completionTokens;
    private int totalTokens;
    private int modelCalls;
}
