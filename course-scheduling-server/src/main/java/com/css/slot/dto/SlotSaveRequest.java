package com.css.slot.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 时段模板新增/编辑请求（全量覆盖 startTime/endTime；name 可选，缺省由服务端按起止时间生成）。
 * startTime/endTime 以 "HH:mm" 字符串传输，由 SlotService 严格解析（格式非法 → 40002）；
 * startTime 必须早于 endTime（否则 40001）。
 */
public record SlotSaveRequest(
        @Size(max = 10, message = "时段名称长度须为 1–10 个字符")
        String name,
        @NotBlank(message = "开始时间不能为空")
        String startTime,
        @NotBlank(message = "结束时间不能为空")
        String endTime) {
}
