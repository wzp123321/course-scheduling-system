package com.css.schedule.vo;

import com.css.slot.vo.SlotVO;

import java.time.LocalDate;
import java.util.List;

/**
 * 排课网格数据（api-contract.md §8.1 响应 data）。
 */
public record ScheduleGridVO(
        String month,
        LocalDate today,
        boolean editable,
        LocalDate editableFromDate,
        LocalDate editableToDate,
        GridSubjectVO subject,
        List<SlotVO> slots,
        List<ScheduleDayVO> days,
        List<PoolStudentVO> students,
        List<DeferredCardVO> deferred,
        int deferredTotal) {
}
