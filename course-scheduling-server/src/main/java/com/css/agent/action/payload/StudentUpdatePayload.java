package com.css.agent.action.payload;

public record StudentUpdatePayload(Long studentId, String name, String gender, String gradeCode, String address,
                                   String parentName, String parentPhone, String school, String remark) {
}
