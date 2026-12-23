package com.css.agent.context;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 页面上下文（design-detail 6.3）：只允许 routeName/month/date/subjectId/studentId/lessonId/billId/refundId/refundPendingId。
 * <p>未知字段被捕获到 {@link #unknownFields}，由 {@code AgentContextPolicy} 统一拒绝（40001）。
 * 上下文只作线索，不改变身份、金额、状态或工具清单。</p>
 */
@Data
public class AgentPageContext {

    private String routeName;
    private String month;
    private String date;
    private Long subjectId;
    private Long studentId;
    private Long lessonId;
    private Long billId;
    private Long refundId;
    private Long refundPendingId;

    @JsonIgnore
    private final Map<String, Object> unknownFields = new LinkedHashMap<>();

    @JsonAnySetter
    public void captureUnknown(String name, Object value) {
        unknownFields.put(name, value);
    }

    @JsonIgnore
    public boolean hasUnknownFields() {
        return !unknownFields.isEmpty();
    }

    @JsonIgnore
    public Map<String, Object> unknownFields() {
        return unknownFields;
    }

    public static AgentPageContext empty() {
        return new AgentPageContext();
    }

    @JsonIgnore
    public boolean isEmpty() {
        return routeName == null && month == null && date == null && subjectId == null && studentId == null
                && lessonId == null && billId == null && refundId == null && refundPendingId == null;
    }
}
