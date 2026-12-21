package com.css.schedule.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 批量保存排课请求体（api-contract.md §8.2）。
 */
public record ScheduleSaveRequest(
        @NotNull(message = "subjectId 不能为空") Long subjectId,
        String month,
        @NotNull(message = "changes 不能为空") List<@Valid ScheduleChangeRequest> changes) {
}
