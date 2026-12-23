package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentConversationSummaryVO {
    private Long id;
    private String area;
    private String title;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
