package com.css.lesson.dto;

import com.css.common.log.dto.OpMeta;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 后台纠错请求体（api-contract.md §7.4）：仅允许 已完成/部分上课 ↔ 请假。
 * targetStatus=PARTIAL 时 actualMinutes 必填，由服务校验（40001）。
 */
public record LessonCorrectRequest(
        @NotBlank(message = "目标状态不能为空") String targetStatus,
        Integer actualMinutes,
        @Size(max = 500, message = "备注不能超过 500 个字符") String remark,
        @Size(max = 3, message = "最多上传 3 张图片") List<Long> attachmentIds,
        @Valid LessonNoteRequest note,
        @Size(max = 20, message = "请假原因类型不能超过 20 个字符") String reasonType,
        @Size(max = 500, message = "请假原因说明不能超过 500 个字符") String reasonDetail) {

    public LessonCorrectRequest(String targetStatus, Integer actualMinutes, String remark,
                                List<Long> attachmentIds, LessonNoteRequest note) {
        this(targetStatus, actualMinutes, remark, attachmentIds, note, null, null);
    }

    public OpMeta toMeta() {
        return new OpMeta(remark == null ? "" : remark, attachmentIds == null ? List.of() : attachmentIds,
                reasonType, reasonDetail, null);
    }
}
