package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOccupantVO {
    private Long studentId;
    private String studentName;
    private Long lessonId;
    private String date;
    private Long slotId;
    private String slotName;
    private String startTime;
    private String endTime;
}
