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
public class AgentRunVO {
    private Long id;
    private Long conversationId;
    private String area;
    private String status;
    private String model;
    private String promptVersion;
    private String toolSchemaVersion;
    private AgentUsageVO usage;
    private AgentRunRouteSummaryVO route;
    private Integer stepCount;
    private Boolean cancelRequested;
    private String errorCode;
    private String errorMessage;
    private Long finalMessageId;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private LocalDateTime createdAt;
}
