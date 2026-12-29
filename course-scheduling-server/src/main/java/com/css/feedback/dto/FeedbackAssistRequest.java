package com.css.feedback.dto;

import jakarta.validation.constraints.Size;

/** AI 辅助提问请求：根据已填写的类别、标题与描述生成针对性追问。 */
public record FeedbackAssistRequest(
        @Size(max = 20, message = "反馈类别过长") String category,
        @Size(max = 100, message = "标题不能超过 100 个字符") String title,
        @Size(max = 2000, message = "描述不能超过 2000 个字符") String content) {
}
