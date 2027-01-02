package com.css.feedback.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 提交使用反馈请求。 */
public record FeedbackCreateRequest(
        @NotBlank(message = "请选择反馈类别")
        @Size(max = 20, message = "反馈类别不能超过 20 个字符")
        String category,
        @NotBlank(message = "请填写反馈标题")
        @Size(max = 100, message = "标题不能超过 100 个字符")
        String title,
        @NotBlank(message = "请填写问题或建议")
        @Size(max = 2000, message = "描述不能超过 2000 个字符")
        String content,
        @Size(max = 100, message = "联系方式不能超过 100 个字符")
        String contact,
        @Size(max = 300, message = "页面信息不能超过 300 个字符")
        String pageContext,
        @Size(max = 5, message = "AI 追问最多 5 个")
        List<@Size(max = 300, message = "单个追问不能超过 300 个字符") String> aiQuestions,
        @Size(max = 5, message = "补充回答最多 5 个")
        List<@Size(max = 1000, message = "单条回答不能超过 1000 个字符") String> aiAnswers) {
}
