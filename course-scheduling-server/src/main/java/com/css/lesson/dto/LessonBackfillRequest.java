package com.css.lesson.dto;

import com.css.common.log.dto.OpMeta;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 历史遗留待上课补录请求体：目标状态仅为 COMPLETED / PARTIAL / LEAVE，备注说明必填。
 * PARTIAL 的实上时长与 LEAVE 的原因类目/说明由服务层校验（40001）。
 */
public record LessonBackfillRequest(
        @NotBlank(message = "目标状态不能为空") String targetStatus,
        Integer actualMinutes,
        @NotBlank(message = "补录备注说明不能为空")
        @Size(max = 500, message = "备注不能超过 500 个字符") String remark,
        @Size(max = 3, message = "最多上传 3 张图片") List<Long> attachmentIds,
        @Valid LessonNoteRequest note,
        String reasonType,
        String reasonDetail) {

    public OpMeta toMeta() {
        return new OpMeta(remark == null ? "" : remark, attachmentIds == null ? List.of() : attachmentIds,
                reasonType, reasonDetail, null);
    }
}
