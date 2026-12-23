package com.css.agent.dto;

import com.css.agent.context.AgentPageContext;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * POST /api/agent/runs 请求。未知顶层字段被捕获后由服务端拒绝 40001。
 */
@Data
@NoArgsConstructor
public class AgentRunCreateRequest {

    private Long conversationId;
    private String area;
    private String message;
    private AgentPageContext context;
    private String clientRequestId;

    @JsonIgnore
    private final Map<String, Object> unknownFields = new LinkedHashMap<>();

    @JsonAnySetter
    public void captureUnknown(String name, Object value) {
        unknownFields.put(name, value);
    }

    @JsonIgnore
    public Map<String, Object> unknownFields() {
        return unknownFields;
    }
}
