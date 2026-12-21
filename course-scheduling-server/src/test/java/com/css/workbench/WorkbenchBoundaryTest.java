package com.css.workbench;

import com.css.auth.entity.Teacher;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 工作台参数默认值与空数据边界补测（api-contract §14.1–§14.3）：
 * 空月份全 0；未来月份的漏点查询返回空但回显请求月份；仅传 month（不传 date）时
 * date 仍默认服务端今天、month 使用入参，指标按该组合口径计算。
 */
class WorkbenchBoundaryTest extends WorkbenchTestSupport {

    @Test
    void overviewForEmptyMonthReturnsZerosAndEmptyLists() throws Exception {
        Teacher teacher = createTeacher("空数据老师");

        JsonNode data = dataOf(getResult(teacher.getId(), "/api/workbench/overview",
                "date", "2025-01-10", "month", "2025-01"));

        assertEquals("2025-01-10", data.path("date").asText());
        assertEquals("2025-01", data.path("month").asText());
        JsonNode stats = data.path("stats");
        assertEquals(0, stats.path("todayLessonCount").asInt());
        assertEquals(0, stats.path("monthPendingCount").asInt());
        assertEquals(0, stats.path("todoCount").asInt());
        assertEquals(0, stats.path("missedCount").asInt());
        assertEquals(0, data.path("todayLessons").size());
        assertEquals(0, data.path("todos").size());
    }

    @Test
    void missedLessonsForFutureMonthReturnsEmptyButKeepsMonthEcho() throws Exception {
        Teacher teacher = createTeacher("未来漏点老师");
        long chinese = subject("语文").getId();
        var student = createStudent("甲");
        var course = createCourse(teacher.getId(), student.getId(), chinese);
        YearMonth next = DateTimeUtil.currentMonth().plusMonths(1);
        Lesson futureLesson = createLesson(teacher.getId(), course.getId(), "PENDING",
                next.atDay(10), false, LocalTime.of(9, 0), MonthUtil.format(next));

        JsonNode data = dataOf(getResult(teacher.getId(), "/api/workbench/missed-lessons",
                "month", MonthUtil.format(next)));

        assertEquals(MonthUtil.format(next), data.path("month").asText());
        assertEquals(0, data.path("total").asInt(), "未来月份不属于漏点范围");
        assertEquals(0, data.path("lessons").size());
        assertEquals("PENDING", futureLesson.getStatus(), "查询不应修改课次状态");
    }

    @Test
    void overviewMonthParamWithoutDateDefaultsDateToTodayAndUsesProvidedMonth() throws Exception {
        Teacher teacher = createTeacher("仅月份参数老师");
        long chinese = subject("语文").getId();
        var student = createStudent("乙");
        var course = createCourse(teacher.getId(), student.getId(), chinese);
        LocalDate today = DateTimeUtil.today();
        YearMonth current = DateTimeUtil.currentMonth();
        YearMonth next = current.plusMonths(1);
        createLesson(teacher.getId(), course.getId(), "PENDING", today, false,
                LocalTime.of(9, 0), MonthUtil.format(current));
        createLesson(teacher.getId(), course.getId(), "PENDING", next.atDay(5), false,
                LocalTime.of(10, 0), MonthUtil.format(next));

        JsonNode data = dataOf(getResult(teacher.getId(), "/api/workbench/overview",
                "month", MonthUtil.format(next)));

        assertEquals(today.toString(), data.path("date").asText(), "未传 date 时默认服务端今天");
        assertEquals(MonthUtil.format(next), data.path("month").asText());
        assertEquals(1, data.path("todayLessons").size(), "今日课表仍按 date=今天 查询");
        assertEquals(today.toString(), data.path("todayLessons").get(0).path("lessonDate").asText());
        assertEquals(0, data.path("stats").path("monthPendingCount").asInt(),
                "目标月=下月，晚于今天，月内待点数为 0");
        assertEquals(1, data.path("stats").path("missedCount").asInt(),
                "漏点数按 month 的上一自然月（当月）统计未暂停 PENDING");
    }
}
