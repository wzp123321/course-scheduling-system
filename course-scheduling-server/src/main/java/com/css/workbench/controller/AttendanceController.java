package com.css.workbench.controller;

import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.util.MonthUtil;
import com.css.common.web.ApiResponse;
import com.css.workbench.service.AttendanceService;
import com.css.workbench.vo.AttendanceMonthVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;

/** 工作台「上课情况」只读月度聚合。 */
@RestController
@RequestMapping("/api/workbench")
public class AttendanceController {

    private final AttendanceService attendanceService;

    public AttendanceController(AttendanceService attendanceService) {
        this.attendanceService = attendanceService;
    }

    @PostMapping("/attendance")
    public ApiResponse<AttendanceMonthVO> attendance(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(name = "month", required = false) String month,
            @RequestParam(name = "studentId", required = false) Long studentId) {
        YearMonth parsed = month == null || month.isBlank() ? null : MonthUtil.parseMonth(month.trim());
        return ApiResponse.ok(attendanceService.month(teacher.id(), parsed, studentId));
    }
}
