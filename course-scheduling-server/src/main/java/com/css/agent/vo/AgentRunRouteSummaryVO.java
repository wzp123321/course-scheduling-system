package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 运行的工具路由摘要：由既有 {@code tool_route_json} 的 calls[].stage 派生，
 * 只含出现过的阶段与补发次数，不包含提示词正文或模型输入原文。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentRunRouteSummaryVO {
    /** 依出现顺序去重的路由阶段（INITIAL / EXPANSION_1 / EXPANSION_2 / FULL / EXPLAIN_ONLY）。 */
    private List<String> stages;
    /** 补发阶段（EXPANSION_*）的调用次数；未补发为 0。 */
    private Integer expansionCount;
}
