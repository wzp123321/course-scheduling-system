package com.css.slot.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 时段模板排序请求：slotIds 必须恰好是当前教师全部时段 ID 的一个排列。
 */
public record SlotSortRequest(
        @NotEmpty(message = "时段 ID 列表不能为空")
        List<@NotNull(message = "时段 ID 不能为空") Long> slotIds) {
}
