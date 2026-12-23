package com.css.agent.policy;

import com.css.agent.tool.AgentTool;
import com.css.common.enums.SourceClient;
import com.css.common.web.BizException;
import org.springframework.stereotype.Component;

/**
 * 区域策略：admin/workbench 解析、来源端映射、工具区域白名单。
 */
@Component
public class AgentAreaPolicy {

    /** 解析区域；非法/空 → 40001。 */
    public AgentArea parse(String area) {
        AgentArea parsed = AgentArea.fromCode(area);
        if (parsed == null) {
            throw BizException.param("area", "区域取值非法（仅支持 admin/workbench）");
        }
        return parsed;
    }

    public AgentArea parseNullable(String area) {
        if (area == null || area.isBlank()) {
            return null;
        }
        return parse(area);
    }

    public SourceClient sourceOf(AgentArea area) {
        if (area == null) {
            throw new IllegalArgumentException("area 不能为空");
        }
        return area == AgentArea.ADMIN ? SourceClient.WEB_ADMIN : SourceClient.WEB_WORKBENCH;
    }

    /** 当前区域是否允许调用该工具。 */
    public boolean allows(AgentArea area, AgentTool tool) {
        return area != null && tool != null && tool.areas() != null && tool.areas().contains(area);
    }
}
