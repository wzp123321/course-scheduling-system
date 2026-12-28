package com.css.dashboard.controller;

import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.util.MonthUtil;
import com.css.common.web.ApiResponse;
import com.css.dashboard.service.DashboardService;
import com.css.dashboard.vo.DashboardStatsVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 看板接口（api-contract.md §13.1）。
 * month 必填：缺失由全局异常处理器映射 40001，格式非法由 MonthUtil 抛 40002。
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @PostMapping("/stats")
    public ApiResponse<DashboardStatsVO> stats(@CurrentTeacher LoginTeacher teacher,
                                               @RequestParam(name = "month") String month) {
        return ApiResponse.ok(dashboardService.stats(teacher.id(), MonthUtil.parseMonth(month.trim())));
    }
}
