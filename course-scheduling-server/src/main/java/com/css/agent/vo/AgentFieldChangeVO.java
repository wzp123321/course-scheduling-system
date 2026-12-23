package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AgentFieldChangeVO {
    private String field;
    private String label;
    private String before;
    private String after;
}
