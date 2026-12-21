package com.css.schedule.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 排课保存单条变更（api-contract.md §8.2 changes[] 公共字段 + 各类型字段）。
 * <p>日期字段用 String 承载，由服务层严格解析：格式非法 → 40002，缺失/类型由 type 分支校验 → 40001。</p>
 */
public record ScheduleChangeRequest(
        @NotBlank(message = "clientId 不能为空")
        @Size(max = 64, message = "clientId 长度不能超过 64")
        String clientId,

        @NotBlank(message = "type 不能为空")
        String type,

        Long studentId,
        String date,
        Long slotId,
        Long lessonId,
        String toDate,
        Long toSlotId,
        Long originLessonId) {
}
