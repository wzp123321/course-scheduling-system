package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AgentToolSummaryVO {
    private String name;
    private String title;
    private String description;
    private String type;
    private String group;
}
