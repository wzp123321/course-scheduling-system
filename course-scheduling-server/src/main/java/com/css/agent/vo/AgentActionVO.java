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
public class AgentActionVO {
    private Long id;
    private Long runId;
    private Long conversationId;
    private String area;
    private String mode;
    private String kind;
    private String kindLabel;
    private String targetType;
    private Long targetId;
    private String status;
    private String revision;
    private String impactDigest;
    private String traceId;
    private AgentActionPreviewVO preview;
    private AgentActionResultVO result;
    private String errorCode;
    private String errorMessage;
    private LocalDateTime expiresAt;
    private LocalDateTime confirmedAt;
    private LocalDateTime executedAt;
    private LocalDateTime createdAt;
}
