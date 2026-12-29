package com.css.lesson.controller;

import com.css.common.enums.SourceClient;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.lesson.dto.LessonBatchRequest;
import com.css.lesson.service.LessonBatchService;
import com.css.lesson.vo.LessonBatchResultVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 课次批量办理入口：只支持完成与请假，逐节复用既有可操作时间、归属和状态校验。 */
@RestController
@RequestMapping("/api/lessons")
public class LessonBatchController {

    private final LessonBatchService lessonBatchService;

    public LessonBatchController(LessonBatchService lessonBatchService) {
        this.lessonBatchService = lessonBatchService;
    }

    @PostMapping("/batch")
    public ApiResponse<LessonBatchResultVO> batch(@CurrentTeacher LoginTeacher teacher,
                                                  SourceClient source,
                                                  @Valid @RequestBody LessonBatchRequest req) {
        return ApiResponse.ok(lessonBatchService.batch(teacher.id(), source, req));
    }
}
