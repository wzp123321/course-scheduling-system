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
public class AgentActionPreviewVO {
    private String title;
    private String summary;
    private String targetType;
    private Long targetId;
    private String targetLabel;
    @Builder.Default
    private List<AgentFieldChangeVO> changes = new ArrayList<>();
    @Builder.Default
    private List<AgentImpactVO> impacts = new ArrayList<>();
    @Builder.Default
    private List<String> warnings = new ArrayList<>();
    private AgentSchedulePreviewVO schedule;
    private AgentLessonPreviewVO lesson;
    private AgentBillPreviewVO bill;
    private AgentGuideVO guide;
}
