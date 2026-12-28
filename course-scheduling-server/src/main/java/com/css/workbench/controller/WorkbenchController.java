package com.css.workbench.controller;

import com.css.common.security.CurrentTeacher;
import com.css.common.security.LoginTeacher;
import com.css.common.util.MonthUtil;
import com.css.common.web.ApiResponse;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.common.web.PageResult;
import com.css.workbench.service.WorkbenchService;
import com.css.workbench.vo.WorkbenchLessonListVO;
import com.css.workbench.vo.WorkbenchMissedVO;
import com.css.workbench.vo.WorkbenchMonthSummaryVO;
import com.css.workbench.vo.WorkbenchOverviewVO;
import com.css.workbench.vo.WorkbenchStudentVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;

/**
 * 工作台查询接口（api-contract.md §14.1–§14.3）。
 * 三个 GET 均为只读、带 @CurrentTeacher 身份；date/month 可空，默认服务端东八区今天/当月。
 */
@RestController
@RequestMapping("/api/workbench")
public class WorkbenchController {

    private static final DateTimeFormatter STRICT_DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd")
            .withResolverStyle(ResolverStyle.STRICT);

    private final WorkbenchService workbenchService;

    public WorkbenchController(WorkbenchService workbenchService) {
        this.workbenchService = workbenchService;
    }

    @PostMapping("/overview")
    public ApiResponse<WorkbenchOverviewVO> overview(@CurrentTeacher LoginTeacher teacher,
                                                     @RequestParam(name = "date", required = false) String date,
                                                     @RequestParam(name = "month", required = false) String month) {
        return ApiResponse.ok(workbenchService.overview(teacher.id(), parseDate(date), parseMonth(month)));
    }

    @PostMapping("/month-lessons")
    public ApiResponse<WorkbenchLessonListVO> monthLessons(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(name = "month", required = false) String month,
            @RequestParam(name = "subjectId", required = false) Long subjectId,
            @RequestParam(name = "includeDead", required = false, defaultValue = "false") boolean includeDead,
            @RequestParam(name = "page", required = false, defaultValue = "1") int page,
            @RequestParam(name = "size", required = false, defaultValue = "20") int size) {
        return ApiResponse.ok(workbenchService.monthLessonsPage(
                teacher.id(), parseMonth(month), subjectId, includeDead, page, size));
    }

    @PostMapping("/missed-lessons")
    public ApiResponse<WorkbenchMissedVO> missedLessons(@CurrentTeacher LoginTeacher teacher,
                                                        @RequestParam(name = "month", required = false) String month,
                                                        @RequestParam(name = "page", required = false, defaultValue = "1") int page,
                                                        @RequestParam(name = "size", required = false, defaultValue = "20") int size) {
        return ApiResponse.ok(workbenchService.missedLessonsPage(teacher.id(), parseMonth(month), page, size));
    }

    /** 月度小结：已上/已排按 lesson_date、实收按 paid_date 归属所选月，trend 近 6 个月。 */
    @PostMapping("/month-summary")
    public ApiResponse<WorkbenchMonthSummaryVO> monthSummary(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(name = "month", required = false) String month) {
        return ApiResponse.ok(workbenchService.monthSummary(teacher.id(), parseMonth(month)));
    }

    /** 工作台学生精简目录：分页与筛选沿用学生列表，额外附带最近已上课次。 */
    @PostMapping("/students")
    public ApiResponse<PageResult<WorkbenchStudentVO>> students(
            @CurrentTeacher LoginTeacher teacher,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "page", required = false, defaultValue = "1") int page,
            @RequestParam(name = "size", required = false, defaultValue = "20") int size) {
        return ApiResponse.ok(workbenchService.students(teacher.id(), keyword, status, page, size));
    }

    /** 空串按未提供处理；格式非法抛 40002。默认服务端今天由 service 决定。 */
    private static LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text.trim(), STRICT_DATE);
        } catch (DateTimeParseException ex) {
            throw BizException.of(ErrorCode.DATE_FORMAT_INVALID, "日期格式非法，须为 YYYY-MM-DD");
        }
    }

    /** 空串按未提供处理；格式非法由 MonthUtil 抛 40002。 */
    private static YearMonth parseMonth(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        return MonthUtil.parseMonth(text.trim());
    }
}
