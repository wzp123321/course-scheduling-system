package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentBillPreviewItemVO {
    private String itemType;
    private String sourceMonth;
    private Integer lessonCount;
    private Integer unitPrice;
    private Integer subtotal;
}
