package com.css.agent.tool;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 单次模型调用的工具路由结果（design-detail §2.2），不可变。
 *
 * @param step      当前运行步数（1 起）
 * @param stage     路由阶段（首轮/补发/full/解释）
 * @param mode      路由模式
 * @param groups    本次已启用并实际有工具下发的分组（有序，按枚举名排序）
 * @param toolNames 本次下发的工具名清单（保持 {@link AgentToolRegistry#forArea} 的名称序）
 * @param reason    ASCII 原因码，仅用于排查，不进入模型上下文
 */
public record AgentToolRouteDecision(int step, AgentToolRouteStage stage, AgentToolRouteMode mode,
                                     Set<AgentToolGroup> groups, List<String> toolNames, String reason) {

    public AgentToolRouteDecision {
        // 防御性拷贝并保序：分组按传入顺序（选择器始终按枚举名排序后传入），工具名保持列表顺序
        LinkedHashSet<AgentToolGroup> orderedGroups = new LinkedHashSet<>();
        if (groups != null) {
            for (AgentToolGroup group : groups) {
                if (group != null) {
                    orderedGroups.add(group);
                }
            }
        }
        groups = Collections.unmodifiableSet(orderedGroups);
        toolNames = toolNames == null ? List.of() : List.copyOf(toolNames);
        stage = stage == null ? AgentToolRouteStage.INITIAL : stage;
        mode = mode == null ? AgentToolRouteMode.SELECTIVE : mode;
        reason = reason == null ? "" : reason;
    }
}
