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
public class AgentGuideVO {
    private String summary;
    @Builder.Default
    private List<AgentGuideLinkVO> links = new ArrayList<>();
}
