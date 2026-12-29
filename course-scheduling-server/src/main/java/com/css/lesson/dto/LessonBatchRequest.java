package com.css.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 批量办理请求：一次提交多节课统一完成或请假；请假共用同一原因类目与说明。
 * 部分上课因每节实上时长不同，不纳入批量办理。
 */
public record LessonBatchRequest(
        @NotEmpty(message = "请选择要办理的课次") @Size(max = 100, message = "一次最多办理 100 节课")
        List<Long> lessonIds,
        @NotBlank(message = "办理动作不能为空") String action,
        @Size(max = 500, message = "备注不能超过 500 个字符") String remark,
        @Size(max = 3, message = "最多上传 3 张图片") List<Long> attachmentIds,
        String reasonType,
        String reasonDetail) {
}
