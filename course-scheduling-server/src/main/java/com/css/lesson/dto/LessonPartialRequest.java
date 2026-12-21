package com.css.lesson.dto;

import com.css.common.log.dto.OpMeta;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 部分上课请求体（api-contract.md §7.3.2）：实上时长必填（分钟），1 ≤ actualMinutes < plannedMinutes 由服务校验。
 */
public record LessonPartialRequest(
        @NotNull(message = "实上时长不能为空")
        @Min(value = 1, message = "实上时长必须大于等于 1 分钟") Integer actualMinutes,
        @Size(max = 500, message = "备注不能超过 500 个字符") String remark,
        @Size(max = 3, message = "最多上传 3 张图片") List<Long> attachmentIds,
        @Valid LessonNoteRequest note) {

    public OpMeta toMeta() {
        return new OpMeta(remark == null ? "" : remark, attachmentIds == null ? List.of() : attachmentIds);
    }
}
