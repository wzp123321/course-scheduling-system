package com.css.feedback.dto;

/** 开发者收件箱筛选条件。 */
public record FeedbackInboxQuery(
        String status,
        String category,
        String keyword) {
}
