package com.css.schedule.controller;

import com.css.common.enums.SourceClient;
import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.web.ApiResponse;
import com.css.schedule.dto.ScheduleSaveRequest;
import com.css.schedule.service.ScheduleService;
import com.css.schedule.vo.ScheduleGridVO;
import com.css.schedule.vo.ScheduleSaveResultVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 排课接口（api-contract.md §8）：网格数据 + 批量保存。
 * 教师身份只取自令牌（@CurrentTeacher），写请求 X-Source-Client 由 SourceClientFilter 统一校验。
 */
@RestController
@RequestMapping("/api/schedule")
public class ScheduleController {

    private final ScheduleService scheduleService;

    public ScheduleController(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @PostMapping
    public ApiResponse<ScheduleGridVO> grid(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(name = "subjectId") Long subjectId,
            @RequestParam(name = "month") String month) {
        return ApiResponse.ok(scheduleService.getGrid(teacher.id(), subjectId, month));
    }

    @PostMapping("/save")
    public ApiResponse<ScheduleSaveResultVO> save(
            @CurrentTeacher LoginTeacher teacher,
            SourceClient source,
            @Valid @RequestBody(required = false) ScheduleSaveRequest req) {
        return ApiResponse.ok(scheduleService.save(teacher.id(), source, req));
    }
}
