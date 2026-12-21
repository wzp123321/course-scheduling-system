package com.css.lesson.dto;

import com.css.common.log.dto.OpMeta;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 请假请求体（api-contract.md §7.3.3）：备注、图片附件均可选。
 */
public record LessonLeaveRequest(
        @Size(max = 500, message = "备注不能超过 500 个字符") String remark,
        @Size(max = 3, message = "最多上传 3 张图片") List<Long> attachmentIds) {

    public OpMeta toMeta() {
        return new OpMeta(remark == null ? "" : remark, attachmentIds == null ? List.of() : attachmentIds);
    }
}
