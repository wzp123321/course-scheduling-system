package com.css.lesson.controller;

import com.css.common.enums.SourceClient;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.lesson.dto.LessonCorrectRequest;
import com.css.lesson.service.LessonService;
import com.css.lesson.vo.LessonActionVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 课次实上时长纠错：独立接口，保留原 /correct 的请假互改规则与既有调用兼容。
 */
@RestController
@RequestMapping("/api/lessons")
public class LessonActualCorrectionController {

    private final LessonService lessonService;

    public LessonActualCorrectionController(LessonService lessonService) {
        this.lessonService = lessonService;
    }

    /** 已完成 ↔ 部分上课，以及部分上课调整实上时长；不涉及请假与顺延记录。 */
    @PostMapping("/{id}/correct-actual")
    public ApiResponse<LessonActionVO> correctActual(@CurrentTeacher LoginTeacher teacher,
                                                     SourceClient source,
                                                     @PathVariable("id") Long id,
                                                     @Valid @RequestBody LessonCorrectRequest req) {
        return ApiResponse.ok(lessonService.correctActual(teacher.id(), source, id, req));
    }
}
