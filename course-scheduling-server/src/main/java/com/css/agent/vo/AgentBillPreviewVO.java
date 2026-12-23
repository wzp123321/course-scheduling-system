package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentBillPreviewVO {
    private Long billId;
    private Long studentId;
    private String studentName;
    private String month;
    private Integer itemsSubtotal;
    private Integer deductionTotal;
    private Integer totalAmount;
    private String beforeStatus;
    private String beforeStatusLabel;
    private String afterStatus;
    private String afterStatusLabel;
    private String paidDate;
    private Boolean paidDateDefaulted;
    private List<AgentBillPreviewItemVO> items;
}
