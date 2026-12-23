package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AgentStatusVO {
    private boolean enabled;
    private boolean modelConfigured;
    private String disabledReason;
    private String area;
    private String areaLabel;
    private List<AgentToolSummaryVO> tools;
    private Limits limits;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Limits {
        private int actionTtlSeconds;
        private int maxMessageChars;
        private int retentionDays;
    }
}
