package com.css.lesson.controller;

import com.css.common.enums.SourceClient;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.common.web.PageResult;
import com.css.lesson.dto.LessonCompleteRequest;
import com.css.lesson.dto.LessonCorrectRequest;
import com.css.lesson.dto.LessonLeaveRequest;
import com.css.lesson.dto.LessonNoteBatchRequest;
import com.css.lesson.dto.LessonNoteRequest;
import com.css.lesson.dto.LessonPartialRequest;
import com.css.lesson.dto.LessonQueryParam;
import com.css.lesson.service.LessonService;
import com.css.lesson.vo.LessonActionVO;
import com.css.lesson.vo.LessonDetailVO;
import com.css.lesson.vo.LessonListItemVO;
import com.css.lesson.vo.LessonNoteVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 课次接口（api-contract.md §7）：列表、详情、完成 / 部分上课 / 请假、后台纠错、课后记录补录与修改。
 * 教师身份只取自令牌（@CurrentTeacher），写请求 X-Source-Client 由 SourceClientFilter 统一校验。
 */
@RestController
@RequestMapping("/api/lessons")
public class LessonController {

    private final LessonService lessonService;

    public LessonController(LessonService lessonService) {
        this.lessonService = lessonService;
    }

    @PostMapping
    public ApiResponse<PageResult<LessonListItemVO>> list(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(name = "month", required = false) String month,
            @RequestParam(name = "startDate", required = false) String startDate,
            @RequestParam(name = "endDate", required = false) String endDate,
            @RequestParam(name = "studentId", required = false) Long studentId,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "subjectId", required = false) Long subjectId,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "includeDead", required = false) Boolean includeDead,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        LessonQueryParam param = new LessonQueryParam(month, startDate, endDate, studentId, keyword,
                subjectId, status, includeDead, page, size);
        return ApiResponse.ok(lessonService.page(teacher.id(), param));
    }

    @PostMapping("/{id}")
    public ApiResponse<LessonDetailVO> detail(@CurrentTeacher LoginTeacher teacher,
                                              @PathVariable("id") Long lessonId) {
        return ApiResponse.ok(lessonService.detail(teacher.id(), lessonId));
    }

    @PostMapping("/{id}/complete")
    public ApiResponse<LessonActionVO> complete(@CurrentTeacher LoginTeacher teacher,
                                                SourceClient source,
                                                @PathVariable("id") Long lessonId,
                                                @Valid @RequestBody(required = false) LessonCompleteRequest req) {
        return ApiResponse.ok(lessonService.complete(teacher.id(), source, lessonId, req));
    }

    @PostMapping("/{id}/partial")
    public ApiResponse<LessonActionVO> partial(@CurrentTeacher LoginTeacher teacher,
                                               SourceClient source,
                                               @PathVariable("id") Long lessonId,
                                               @Valid @RequestBody(required = false) LessonPartialRequest req) {
        return ApiResponse.ok(lessonService.partial(teacher.id(), source, lessonId, req));
    }

    @PostMapping("/{id}/leave")
    public ApiResponse<LessonActionVO> leave(@CurrentTeacher LoginTeacher teacher,
                                             SourceClient source,
                                             @PathVariable("id") Long lessonId,
                                             @Valid @RequestBody(required = false) LessonLeaveRequest req) {
        return ApiResponse.ok(lessonService.leave(teacher.id(), source, lessonId, req));
    }

    @PostMapping("/{id}/correct")
    public ApiResponse<LessonActionVO> correct(@CurrentTeacher LoginTeacher teacher,
                                               SourceClient source,
                                               @PathVariable("id") Long lessonId,
                                               @Valid @RequestBody(required = false) LessonCorrectRequest req) {
        return ApiResponse.ok(lessonService.correct(teacher.id(), source, lessonId, req));
    }

    /** 批量取课后记录（api-contract.md §7.2.1）：一次最多 100 个课次，仅返回当前教师名下已有记录的。 */
    @PostMapping("/notes/batch")
    public ApiResponse<List<LessonNoteVO>> batchNotes(@CurrentTeacher LoginTeacher teacher,
                                                      @Valid @RequestBody LessonNoteBatchRequest req) {
        return ApiResponse.ok(lessonService.listNotes(teacher.id(), req));
    }

    @PostMapping("/{id}/note")
    public ApiResponse<LessonNoteVO> createNote(@CurrentTeacher LoginTeacher teacher,
                                                @PathVariable("id") Long lessonId,
                                                @Valid @RequestBody(required = false) LessonNoteRequest req) {
        return ApiResponse.ok(lessonService.createNote(teacher.id(), lessonId, req));
    }

    @PostMapping("/{id}/note/update")
    public ApiResponse<LessonNoteVO> updateNote(@CurrentTeacher LoginTeacher teacher,
                                                @PathVariable("id") Long lessonId,
                                                @Valid @RequestBody(required = false) LessonNoteRequest req) {
        return ApiResponse.ok(lessonService.updateNote(teacher.id(), lessonId, req));
    }
}
