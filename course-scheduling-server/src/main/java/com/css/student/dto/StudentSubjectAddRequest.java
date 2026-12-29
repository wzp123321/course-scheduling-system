package com.css.student.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 既有学生新增学科请求：为在读或暂停学生补充一门启用学科，同时新增收费标准与一轮课程。
 */
public record StudentSubjectAddRequest(
        @NotNull(message = "学科不能为空") Long subjectId,
        @NotNull(message = "单价不能为空")
        @Min(value = PriceItemRequest.UNIT_PRICE_MIN, message = "单价必须大于等于 1 分")
        @Max(value = PriceItemRequest.UNIT_PRICE_MAX, message = "单价不能超过 9999900 分")
        Integer unitPrice) {
}
