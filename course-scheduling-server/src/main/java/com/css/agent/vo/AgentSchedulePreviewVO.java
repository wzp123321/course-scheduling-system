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
public class AgentSchedulePreviewVO {
    private Long subjectId;
    private String subjectName;
    private String month;
    @Builder.Default
    private List<AgentScheduleItemVO> items = new ArrayList<>();
    @Builder.Default
    private List<AgentScheduleConflictVO> conflicts = new ArrayList<>();
    @Builder.Default
    private List<String> affectedBillMonths = new ArrayList<>();
}
