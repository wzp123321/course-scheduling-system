package com.css.agent.action.payload;

import java.util.List;

public record StudentCreatePayload(String name, String gender, String gradeCode, String address, String parentName,
                                   String parentPhone, String school, String remark, List<PricePayload> prices) {
    public record PricePayload(Long subjectId, Integer unitPrice) {
    }
}
