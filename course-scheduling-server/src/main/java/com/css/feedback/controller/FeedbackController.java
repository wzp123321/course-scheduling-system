package com.css.feedback.controller;

import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.feedback.dto.FeedbackAssistRequest;
import com.css.feedback.dto.FeedbackCreateRequest;
import com.css.feedback.dto.FeedbackInboxQuery;
import com.css.feedback.dto.FeedbackInboxUpdateRequest;
import com.css.feedback.dto.FeedbackReplyRequest;
import com.css.feedback.model.FeedbackRecord;
import com.css.feedback.service.FeedbackService;
import com.css.feedback.vo.FeedbackAssistVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 使用反馈入口：教师侧提交/追问/追加说明，开发者口令保护的收件箱处理。 */
@RestController
@RequestMapping("/api/feedback")
public class FeedbackController {

    private final FeedbackService feedbackService;

    public FeedbackController(FeedbackService feedbackService) {
        this.feedbackService = feedbackService;
    }

    @PostMapping("/assist")
    public ApiResponse<FeedbackAssistVO> assist(@Valid @RequestBody(required = false) FeedbackAssistRequest req) {
        return ApiResponse.ok(feedbackService.assist(req));
    }

    @PostMapping
    public ApiResponse<FeedbackRecord> create(@CurrentTeacher LoginTeacher teacher,
                                              @Valid @RequestBody FeedbackCreateRequest req) {
        return ApiResponse.ok(feedbackService.create(teacher.id(), req));
    }

    @PostMapping("/mine")
    public ApiResponse<List<FeedbackRecord>> mine(@CurrentTeacher LoginTeacher teacher) {
        return ApiResponse.ok(feedbackService.listMine(teacher.id()));
    }

    @PostMapping("/{id}/reply")
    public ApiResponse<FeedbackRecord> reply(@CurrentTeacher LoginTeacher teacher,
                                             @PathVariable("id") Long id,
                                             @Valid @RequestBody FeedbackReplyRequest req) {
        return ApiResponse.ok(feedbackService.reply(teacher.id(), id, req));
    }

    @PostMapping("/inbox/list")
    public ApiResponse<List<FeedbackRecord>> inbox(
            @RequestHeader(value = "X-Feedback-Inbox-Token", required = false) String token,
            @Valid @RequestBody(required = false) FeedbackInboxQuery query) {
        return ApiResponse.ok(feedbackService.inbox(token, query));
    }

    @PostMapping("/inbox/{id}/update")
    public ApiResponse<FeedbackRecord> updateInbox(
            @RequestHeader(value = "X-Feedback-Inbox-Token", required = false) String token,
            @PathVariable("id") Long id,
            @Valid @RequestBody FeedbackInboxUpdateRequest req) {
        return ApiResponse.ok(feedbackService.updateInbox(token, id, req));
    }
}
