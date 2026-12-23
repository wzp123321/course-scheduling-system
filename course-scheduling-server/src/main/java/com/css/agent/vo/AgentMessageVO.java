package com.css.agent.vo;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentMessageVO {
    private Long id;
    private Long conversationId;
    private Long runId;
    private String role;
    private String content;
    private JsonNode meta;
    private Long actionId;
    private LocalDateTime createdAt;
}
