package com.css.slot.vo;

import java.time.LocalTime;

/**
 * 时段模板视图（api-contract.md §6 SlotVO）。
 * plannedMinutes 由服务端按 endTime - startTime 推导，不落库。
 */
public record SlotVO(
        Long id,
        String name,
        LocalTime startTime,
        LocalTime endTime,
        int plannedMinutes,
        int sortOrder) {
}
