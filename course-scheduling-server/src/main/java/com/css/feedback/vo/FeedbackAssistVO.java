package com.css.feedback.vo;

import java.util.List;

/** AI 辅助提问结果；AI 不可用时使用模板追问。 */
public record FeedbackAssistVO(
        List<String> questions,
        boolean aiUsed,
        String notice) {
}
