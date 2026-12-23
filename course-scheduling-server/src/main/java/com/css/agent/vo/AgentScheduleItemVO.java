package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentScheduleItemVO {
    private String clientId;
    private String type;
    private String typeLabel;
    private Long lessonId;
    private Long originLessonId;
    private Long studentId;
    private String studentName;
    private String date;
    private Long slotId;
    private String slotName;
    private String fromDate;
    private Long fromSlotId;
    private String fromSlotName;
    private String description;
    private Boolean executable;
}
