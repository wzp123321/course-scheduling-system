package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentScheduleConflictVO {
    private String clientId;
    private String type;
    private Long lessonId;
    private Long originLessonId;
    private String date;
    private Long slotId;
    private Long studentId;
    private String reason;
    private String reasonLabel;
    private AgentOccupantVO occupant;
}
