package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AgentRunCreatedVO {
    private Long runId;
    private Long conversationId;
    private String status;
    private boolean duplicate;
}
