package com.css.feedback.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 开发者处理反馈：更新状态、备注并可选回复用户。 */
public record FeedbackInboxUpdateRequest(
        @NotBlank(message = "请选择反馈状态")
        String status,
        @Size(max = 1000, message = "开发者备注不能超过 1000 个字符")
        String developerNote,
        @Size(max = 1000, message = "回复不能超过 1000 个字符")
        String reply) {
}
