package com.css.student.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 批量状态调整请求：对所选学生执行同一状态操作（暂停/恢复/结课），共用备注与暂停原因。
 */
public record StudentBatchStatusRequest(
        @NotEmpty(message = "请选择学生")
        @Size(max = 100, message = "单次最多调整 100 名学生")
        List<Long> studentIds,
        @NotBlank(message = "请选择状态操作")
        String action,
        @Size(max = 500, message = "备注不能超过 500 个字符")
        String remark,
        @Size(max = 3, message = "最多上传 3 张图片")
        List<Long> attachmentIds,
        String reasonType,
        String reasonDetail) {

    public StudentStateRequest toStateRequest() {
        return new StudentStateRequest(remark, attachmentIds, reasonType, reasonDetail);
    }
}
