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
public class AgentLessonPreviewVO {
    private Long lessonId;
    private Long studentId;
    private String studentName;
    private String subjectName;
    private String date;
    private String slotName;
    private String beforeStatus;
    private String beforeStatusLabel;
    private String afterStatus;
    private String afterStatusLabel;
    private Integer plannedMinutes;
    private Integer actualMinutes;
    private Integer shortMinutes;
    private Integer unitPrice;
    private Integer deductionAmount;
    @Builder.Default
    private List<String> warnings = new ArrayList<>();
}
