package com.css.dashboard.service;

import com.css.common.enums.BillStatus;
import com.css.common.enums.StudentStatus;
import com.css.common.util.MonthUtil;
import com.css.dashboard.mapper.DashboardMapper;
import com.css.dashboard.vo.DashboardStatsVO;
import com.css.dashboard.vo.DashboardTrendAggregateRow;
import com.css.dashboard.vo.DashboardTrendMonthVO;
import com.css.dashboard.vo.DashboardTrendVO;
import com.css.lesson.service.LessonQuery;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 看板统计（tasks 7.2 / api-contract.md §13.1 / backend-design §3.8）。
 * 纯只读聚合：不依赖服务器当前时间，统计月份完全由入参 month 决定；所有查询限定当前教师。
 */
@Service
public class DashboardService {

    private final DashboardMapper dashboardMapper;

    public DashboardService(DashboardMapper dashboardMapper) {
        this.dashboardMapper = dashboardMapper;
    }

    /**
     * 四项指标（空月份全 0）。
     *
     * @param teacherId 当前教师（只来自 JWT）
     * @param month     统计月份，必填；格式非法由 controller 抛 40002
     */
    public DashboardStatsVO stats(Long teacherId, YearMonth month) {
        String monthText = MonthUtil.format(month);
        LocalDate firstDay = month.atDay(1);
        LocalDate lastDay = month.atEndOfMonth();

        long scheduled = dashboardMapper.scheduledLessonCount(teacherId, monthText, LessonQuery.LIVE);
        long completed = dashboardMapper.completedLessonCount(teacherId, monthText, LessonQuery.TAUGHT);
        long income = dashboardMapper.actualIncome(teacherId, BillStatus.PAID.getCode(), firstDay, lastDay);
        long activeStudents = dashboardMapper.activeStudentCount(teacherId, StudentStatus.ACTIVE.getCode());

        return new DashboardStatsVO(monthText,
                toInt(scheduled), toInt(completed), toInt(income), toInt(activeStudents));
    }

    /**
     * 近 6 个月趋势：一次 SQL 聚合 [endMonth.minusMonths(5), endMonth]，缺月补 0。
     * 不依赖服务器当前时间；状态集合仅取自 LessonQuery / BillStatus。
     *
     * @param teacherId 当前教师（只来自 JWT）
     * @param endMonth  末月，必填；格式非法由 controller 抛 40002
     */
    public DashboardTrendVO trend(Long teacherId, YearMonth endMonth) {
        YearMonth startMonth = endMonth.minusMonths(5);
        LocalDate startDay = startMonth.atDay(1);
        LocalDate endDay = endMonth.atEndOfMonth();

        List<DashboardTrendAggregateRow> rows = dashboardMapper.selectTrendAggregate(
                teacherId,
                MonthUtil.format(startMonth),
                MonthUtil.format(endMonth),
                startDay,
                endDay,
                LessonQuery.LIVE,
                LessonQuery.TAUGHT,
                BillStatus.PAID.getCode());

        Map<String, DashboardTrendAggregateRow> byMonth = new HashMap<>();
        if (rows != null) {
            for (DashboardTrendAggregateRow row : rows) {
                if (row != null && row.month() != null) {
                    byMonth.put(row.month(), row);
                }
            }
        }

        List<DashboardTrendMonthVO> months = new ArrayList<>(6);
        for (int i = 0; i < 6; i++) {
            String monthText = MonthUtil.format(startMonth.plusMonths(i));
            DashboardTrendAggregateRow row = byMonth.get(monthText);
            months.add(new DashboardTrendMonthVO(monthText,
                    row == null ? 0 : toInt(row.scheduledLessons()),
                    row == null ? 0 : toInt(row.completedLessons()),
                    row == null ? 0 : toInt(row.actualIncome())));
        }
        return new DashboardTrendVO(months);
    }

    private static int toInt(long value) {
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) value;
    }
}
