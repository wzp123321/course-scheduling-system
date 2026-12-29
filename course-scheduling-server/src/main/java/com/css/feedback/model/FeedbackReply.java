package com.css.feedback.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 反馈对话消息：用户追加说明或开发者回复。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FeedbackReply {

    /** USER / DEVELOPER */
    private String author;

    private String content;

    private LocalDateTime createdAt;
}
