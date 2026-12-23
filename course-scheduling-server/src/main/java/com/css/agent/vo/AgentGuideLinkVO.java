package com.css.agent.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.LinkedHashMap;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentGuideLinkVO {
    private String targetArea;
    private String intent;
    private String route;
    private Map<String, String> query;
    private String objectType;
    private Long objectId;
    private String label;

    public static AgentGuideLinkVO fromRegistryLink(Map<String, Object> link) {
        AgentGuideLinkVO vo = new AgentGuideLinkVO();
        vo.setTargetArea((String) link.get("targetArea"));
        vo.setIntent((String) link.get("intent"));
        vo.setRoute((String) link.get("route"));
        vo.setObjectType((String) link.get("objectType"));
        Object id = link.get("objectId");
        if (id instanceof Number number) {
            vo.setObjectId(number.longValue());
        }
        vo.setLabel((String) link.get("label"));
        Map<String, String> query = new LinkedHashMap<>();
        Object rawQuery = link.get("query");
        if (rawQuery instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (e.getKey() != null) {
                    query.put(String.valueOf(e.getKey()), e.getValue() == null ? null : String.valueOf(e.getValue()));
                }
            }
        }
        vo.setQuery(query);
        return vo;
    }
}
