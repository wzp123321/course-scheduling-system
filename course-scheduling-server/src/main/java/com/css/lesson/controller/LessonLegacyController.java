package com.css.lesson.controller;

import com.css.common.enums.SourceClient;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.common.web.PageResult;
import com.css.lesson.dto.LessonBackfillRequest;
import com.css.lesson.dto.LessonLegacyQuery;
import com.css.lesson.service.LessonService;
import com.css.lesson.vo.LessonActionVO;
import com.css.lesson.vo.LessonListItemVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端历史遗留待上课入口：独立接口，不放宽既有工作台与纠错入口的可操作范围。
 */
@RestController
@RequestMapping("/api/lessons")
public class LessonLegacyController {

    private final LessonService lessonService;

    public LessonLegacyController(LessonService lessonService) {
        this.lessonService = lessonService;
    }

    /** 跨月份查询早于上月的待上课课次（当前教师范围内，服务端过滤后分页）。 */
    @PostMapping("/legacy-pending")
    public ApiResponse<PageResult<LessonListItemVO>> legacyPending(@CurrentTeacher LoginTeacher teacher,
                                                                   @Valid @RequestBody(required = false) LessonLegacyQuery query) {
        return ApiResponse.ok(lessonService.pageLegacyPending(teacher.id(), query));
    }

    /** 历史遗留待上课补录：仅管理后台来源可提交，复用既有完成/部分上课/请假状态流转。 */
    @PostMapping("/{id}/backfill")
    public ApiResponse<LessonActionVO> backfill(@CurrentTeacher LoginTeacher teacher,
                                                SourceClient source,
                                                @PathVariable("id") Long id,
                                                @Valid @RequestBody LessonBackfillRequest req) {
        return ApiResponse.ok(lessonService.backfill(teacher.id(), source, id, req));
    }
}
