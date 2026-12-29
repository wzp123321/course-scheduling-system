package com.css.feedback.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 用户追加反馈说明。 */
public record FeedbackReplyRequest(
        @NotBlank(message = "请填写补充说明")
        @Size(max = 1000, message = "补充说明不能超过 1000 个字符")
        String content) {
}
