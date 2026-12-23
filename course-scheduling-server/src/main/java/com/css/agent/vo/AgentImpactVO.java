package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentImpactVO {
    private String type;
    private String label;
    private String description;
    private Long studentId;
    private String studentName;
    private String month;
    private Integer count;
    private Integer amountCents;
}
