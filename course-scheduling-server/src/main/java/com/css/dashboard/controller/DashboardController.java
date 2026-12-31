package com.css.dashboard.controller;

import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.util.MonthUtil;
import com.css.common.web.ApiResponse;
import com.css.dashboard.service.DashboardService;
import com.css.dashboard.vo.DashboardStatsVO;
import com.css.dashboard.vo.DashboardTrendVO;
import com.css.dashboard.vo.TrendMonthRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 看板统计接口（api-contract.md §13.1 / design-detail §1.1）。
 * 教师身份一律取 JWT，统计月份完全由入参决定。
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(
            DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    /** 四项月度指标。 */
    @PostMapping("/stats")
    public ApiResponse<DashboardStatsVO> stats(@CurrentTeacher LoginTeacher teacher,
                                               @RequestParam(name = "month") String month) {
        return ApiResponse.ok(dashboardService.stats(teacher.id(), MonthUtil.parseMonth(month.trim())));
    }

    /** 近 6 个月排课、完成与实收趋势。 */
    @PostMapping("/trend")
    public ApiResponse<DashboardTrendVO> trend(@CurrentTeacher LoginTeacher teacher,
                                               @Valid @RequestBody TrendMonthRequest request) {
        return ApiResponse.ok(dashboardService.trend(teacher.id(), MonthUtil.parseMonth(request.endMonth())));
    }
}
