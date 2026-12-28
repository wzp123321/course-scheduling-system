package com.css.workbench.vo;

import java.time.LocalTime;

/** 列键使用历史课次快照（name + start + end）的组合，不引用当前时段模板。 */
public record AttendanceSlotVO(
        String key,
        String slotName,
        LocalTime slotStart,
        LocalTime slotEnd) {
}
