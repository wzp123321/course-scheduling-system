package com.css.feedback.model;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 一条使用反馈及其 AI 追问、开发者处理状态和往来消息。 */
@Data
public class FeedbackRecord {

    private Long id;

    private Long teacherId;

    private String teacherName;

    /** BUG / SUGGESTION / OTHER */
    private String category;

    private String title;

    private String content;

    /** 用户留下的可选联系方式。 */
    private String contact;

    /** 提交时所在页面或上下文。 */
    private String pageContext;

    private List<String> aiQuestions = new ArrayList<>();

    private List<String> aiAnswers = new ArrayList<>();

    /** NEW / TRIAGED / IN_PROGRESS / RESOLVED / CLOSED */
    private String status = "NEW";

    private String developerNote = "";

    private List<FeedbackReply> replies = new ArrayList<>();

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
