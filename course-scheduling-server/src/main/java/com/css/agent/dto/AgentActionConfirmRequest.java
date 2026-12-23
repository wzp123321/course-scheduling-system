package com.css.agent.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 确认动作请求体：只允许 { expectedRevision: string }；未知字段由控制器拒绝 40001。
 * 确认请求不得携带/修改动作参数，避免旧卡被篡改后仍确认。
 */
@Data
@NoArgsConstructor
public class AgentActionConfirmRequest {

    private String expectedRevision;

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
