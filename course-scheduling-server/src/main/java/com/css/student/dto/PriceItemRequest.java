package com.css.student.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 分学科收费标准项（api-contract.md §5.2 prices[] / §5.6 reopen.prices[] 通用形状）。
 *
 * @param subjectId 学科 ID（必填）
 * @param unitPrice 单价（分/节），1 ≤ unitPrice ≤ 9999900
 */
public record PriceItemRequest(
        @NotNull(message = "学科不能为空")
        Long subjectId,

        @NotNull(message = "单价不能为空")
        @Min(value = PriceItemRequest.UNIT_PRICE_MIN, message = "单价必须大于等于 1 分")
        @Max(value = PriceItemRequest.UNIT_PRICE_MAX, message = "单价不能超过 9999900 分")
        Integer unitPrice) {

    /** 单价下限（分/节）。 */
    public static final int UNIT_PRICE_MIN = 1;
    /** 单价上限（分/节）。 */
    public static final int UNIT_PRICE_MAX = 9999900;
}
