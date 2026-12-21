package com.css.lesson.dto;

import com.css.common.log.dto.OpMeta;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 完成课次请求体（api-contract.md §7.3.1）：备注、图片附件、课后记录均可选。
 */
public record LessonCompleteRequest(
        @Size(max = 500, message = "备注不能超过 500 个字符") String remark,
        @Size(max = 3, message = "最多上传 3 张图片") List<Long> attachmentIds,
        @Valid LessonNoteRequest note) {

    /** 转操作记录附加信息（remark 缺省为空串、附件缺省为空列表）。 */
    public OpMeta toMeta() {
        return new OpMeta(remark == null ? "" : remark, attachmentIds == null ? List.of() : attachmentIds);
    }
}
