package com.css.student.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 改单价请求体（api-contract.md §5.5）：{ "unitPrice": int }，1 ≤ unitPrice ≤ 9999900（分）。
 */
public record StudentPriceUpdateRequest(

        @NotNull(message = "单价不能为空")
        @Min(value = PriceItemRequest.UNIT_PRICE_MIN, message = "单价必须大于等于 1 分")
        @Max(value = PriceItemRequest.UNIT_PRICE_MAX, message = "单价不能超过 9999900 分")
        Integer unitPrice
) {
}
