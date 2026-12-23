package com.css.agent.vo;

import com.css.schedule.vo.ScheduleSaveResultVO;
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
public class AgentActionResultVO {
    private String summary;
    @Builder.Default
    private List<AgentResultFieldVO> fields = new ArrayList<>();
    @Builder.Default
    private List<AgentResultObjectVO> objects = new ArrayList<>();
    private ScheduleSaveResultVO schedule;
}
