package com.css.workbench;

import com.css.auth.entity.Teacher;
import com.css.billing.entity.RefundPending;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 工作台接口（tasks 7.3 / api-contract.md §14.1–§14.3）。
 */
class WorkbenchApiTest extends WorkbenchTestSupport {

    @Test
    void overviewStatsMatchDetailsAndIsolateTeachers() throws Exception {
        Teacher a = createTeacher("王老师");
        Teacher b = createTeacher("李老师");
        long chinese = subject("语文").getId();
        long math = subject("数学").getId();
        var studentA = createStudent("甲");
        var studentB = createStudent("乙");
        var aChinese = createCourse(a.getId(), studentA.getId(), chinese);
        var aMath = createCourse(a.getId(), studentA.getId(), math);
        var bChinese = createCourse(b.getId(), studentB.getId(), chinese);

        LocalDate today = DateTimeUtil.today();
        LocalDate earlier = today.getDayOfMonth() > 1 ? today.minusDays(1) : today;
        YearMonth cur = DateTimeUtil.currentMonth();
        YearMonth prev = cur.minusMonths(1);

        Lesson todayPending = createLesson(a.getId(), aChinese.getId(), "PENDING", today, false, LocalTime.of(9, 0), MonthUtil.format(cur));
        Lesson todayPaused = createLesson(a.getId(), aChinese.getId(), "PENDING", today, true, LocalTime.of(10, 0), MonthUtil.format(cur));
        Lesson todayDone = createLesson(a.getId(), aMath.getId(), "COMPLETED", today, false, LocalTime.of(11, 0), MonthUtil.format(cur));
        createLesson(a.getId(), aChinese.getId(), "PENDING", today.plusDays(1), false, LocalTime.of(12, 0),
                MonthUtil.format(YearMonth.from(today.plusDays(1)))); // 未来只读
        createLesson(a.getId(), aChinese.getId(), "PENDING", earlier, false, LocalTime.of(8, 0), MonthUtil.format(cur));
        createLesson(a.getId(), aMath.getId(), "PENDING", earlier, true, LocalTime.of(13, 0), MonthUtil.format(cur));
        Lesson prevPending = createLesson(a.getId(), aChinese.getId(), "PENDING", prev.atDay(15), false, LocalTime.of(14, 0), MonthUtil.format(prev));
        createLesson(a.getId(), aChinese.getId(), "PENDING", prev.atDay(16), true, LocalTime.of(15, 0), MonthUtil.format(prev));
        Lesson prevDone = createLesson(a.getId(), aChinese.getId(), "COMPLETED", prev.atDay(17), false, LocalTime.of(16, 0), MonthUtil.format(prev));
        Lesson otherTeacherToday = createLesson(b.getId(), bChinese.getId(), "PENDING", today, false, LocalTime.of(9, 0), MonthUtil.format(cur));
        createLesson(b.getId(), bChinese.getId(), "PENDING", prev.atDay(15), false, LocalTime.of(9, 0), MonthUtil.format(prev));

        RefundPending oldTodo = createRefundPending(a.getId(), studentA.getId(),
                prevPending.getId(), MonthUtil.format(prev), "PENDING");
        RefundPending thisTodo = createRefundPending(a.getId(), studentA.getId(),
                todayPending.getId(), MonthUtil.format(cur), "PENDING");
        createRefundPending(a.getId(), studentA.getId(), prevDone.getId(), MonthUtil.format(prev), "PROCESSED");
        RefundPending otherTodo = createRefundPending(b.getId(), studentB.getId(),
                otherTeacherToday.getId(), MonthUtil.format(cur), "PENDING");

        JsonNode data = dataOf(getResult(a.getId(), "/api/workbench/overview"));
        assertEquals(today.toString(), data.path("date").asText());
        assertEquals(MonthUtil.format(cur), data.path("month").asText());
        JsonNode stats = data.path("stats");
        JsonNode todayLessons = data.path("todayLessons");
        JsonNode todos = data.path("todos");

        assertEquals(3, todayLessons.size(), "今日仅本人有日期活课次，含暂停待排");
        assertEquals(todayPending.getId(), todayLessons.get(0).path("lessonId").asLong(), "按 slotStart 升序");
        assertEquals(todayPaused.getId(), todayLessons.get(1).path("lessonId").asLong());
        assertEquals(todayDone.getId(), todayLessons.get(2).path("lessonId").asLong());
        assertEquals("暂停待排", todayLessons.get(1).path("statusLabel").asText());
        assertFalse(todayLessons.get(1).path("operable").asBoolean());
        assertTrue(todayLessons.get(0).path("operable").asBoolean());
        assertFalse(todayLessons.get(2).path("operable").asBoolean(), "已完成不可操作");

        assertEquals(stats.path("todayLessonCount").asInt(), todayLessons.size());
        assertEquals(3, stats.path("todayLessonCount").asInt());
        assertEquals(2, stats.path("monthPendingCount").asInt(), "本月内不晚于今天且未暂停 PENDING");
        assertEquals(2, stats.path("todoCount").asInt());
        assertEquals(stats.path("todoCount").asInt(), todos.size());
        assertEquals(1, stats.path("missedCount").asInt());
        assertEquals(oldTodo.getId(), todos.get(1).path("id").asLong(), "todos 按 id DESC");
        assertEquals(thisTodo.getId(), todos.get(0).path("id").asLong());
        for (JsonNode todo : todos) {
            assertEquals("PENDING", todo.path("status").asText());
        }
        assertFalse(containsId(todos, otherTodo.getId()), "跨教师待办不出现");
        assertFalse(containsId(todayLessons, otherTeacherToday.getId()), "跨教师今日课次不出现");
    }

    @Test
    void monthLessonsFiltersBySubjectAndIncludeDeadAndMarksFutureReadOnly() throws Exception {
        Teacher a = createTeacher("王老师");
        Teacher b = createTeacher("李老师");
        long chinese = subject("语文").getId();
        long math = subject("数学").getId();
        var studentA = createStudent("甲");
        var studentB = createStudent("乙");
        var aChinese = createCourse(a.getId(), studentA.getId(), chinese);
        var aMath = createCourse(a.getId(), studentA.getId(), math);
        var bChinese = createCourse(b.getId(), studentB.getId(), chinese);
        LocalDate today = DateTimeUtil.today();
        YearMonth cur = DateTimeUtil.currentMonth();
        YearMonth prev = cur.minusMonths(1);
        String curText = MonthUtil.format(cur);

        createLesson(a.getId(), aChinese.getId(), "PENDING", today, false, LocalTime.of(9, 0), curText);
        createLesson(a.getId(), aMath.getId(), "PENDING", today, false, LocalTime.of(10, 0), curText);
        createLesson(a.getId(), aChinese.getId(), "COMPLETED", today, false, LocalTime.of(11, 0), curText);
        createLesson(a.getId(), aChinese.getId(), "LEAVE", today, false, LocalTime.of(12, 0), curText);
        // 未来日期仅在仍属当月时纳入本月列表（月末当天可能跨月）
        LocalDate tomorrow = today.plusDays(1);
        boolean tomorrowInMonth = YearMonth.from(tomorrow).equals(cur);
        Lesson future = tomorrowInMonth
                ? createLesson(a.getId(), aChinese.getId(), "PENDING", tomorrow, false, LocalTime.of(13, 0), curText)
                : null;
        createLesson(a.getId(), aChinese.getId(), "PENDING", prev.atDay(10), false, LocalTime.of(9, 0), MonthUtil.format(prev));
        createLesson(b.getId(), bChinese.getId(), "PENDING", today, false, LocalTime.of(9, 0), curText);

        int allCount = tomorrowInMonth ? 4 : 3;
        int chineseCount = tomorrowInMonth ? 3 : 2;
        int deadCount = tomorrowInMonth ? 4 : 3;

        JsonNode all = dataOf(getResult(a.getId(), "/api/workbench/month-lessons", "month", curText));
        assertEquals(curText, all.path("month").asText());
        assertEquals(allCount, all.path("total").asInt(), "跨学科活记录，死记录/跨月/跨教师不计");
        assertEquals(all.path("total").asInt(), all.path("lessons").size());

        JsonNode chineseOnly = dataOf(getResult(a.getId(), "/api/workbench/month-lessons",
                "month", curText, "subjectId", String.valueOf(chinese)));
        assertEquals(chineseCount, chineseOnly.path("total").asInt());
        assertEquals(chinese, chineseOnly.path("subjectId").asLong());
        for (JsonNode lesson : chineseOnly.path("lessons")) {
            assertEquals("语文", lesson.path("subjectName").asText());
        }

        JsonNode withDead = dataOf(getResult(a.getId(), "/api/workbench/month-lessons",
                "month", curText, "subjectId", String.valueOf(chinese), "includeDead", "true"));
        assertEquals(deadCount, withDead.path("total").asInt(), "includeDead=true 额外包含有日期留痕课次");

        // 排序与 operable：未来日期只读，今日待上课可操作
        LocalDate previousDate = null;
        LocalTime previousStart = null;
        for (JsonNode lesson : chineseOnly.path("lessons")) {
            LocalDate date = LocalDate.parse(lesson.path("lessonDate").asText());
            LocalTime start = LocalTime.parse(lesson.path("slotStart").asText());
            if (previousDate != null) {
                assertTrue(date.isAfter(previousDate) || (date.isEqual(previousDate) && !start.isBefore(previousStart)));
            }
            previousDate = date;
            previousStart = start;
        }
        boolean todayOperable = false;
        for (JsonNode lesson : chineseOnly.path("lessons")) {
            if (future != null && lesson.path("lessonId").asLong() == future.getId()) {
                assertFalse(lesson.path("operable").asBoolean(), "未来日期 operable=false");
            }
            if (lesson.path("lessonDate").asText().equals(today.toString())
                    && "PENDING".equals(lesson.path("status").asText())) {
                todayOperable = lesson.path("operable").asBoolean();
            }
        }
        assertTrue(todayOperable, "今日待上课 operable=true");

        if (!tomorrowInMonth) {
            // 跨月场景：下月课次同样只读
            YearMonth next = cur.plusMonths(1);
            createLesson(a.getId(), aChinese.getId(), "PENDING", next.atDay(5), false, LocalTime.of(9, 0),
                    MonthUtil.format(next));
            JsonNode nextMonth = dataOf(getResult(a.getId(), "/api/workbench/month-lessons",
                    "month", MonthUtil.format(next)));
            assertEquals(1, nextMonth.path("total").asInt());
            assertFalse(nextMonth.path("lessons").get(0).path("operable").asBoolean(), "未来月份课次只读");
        }
    }

    @Test
    void missedLessonsOnlyPreviousMonthPendingAndRejectsCurrentMonth() throws Exception {
        Teacher a = createTeacher("王老师");
        Teacher b = createTeacher("李老师");
        long chinese = subject("语文").getId();
        var studentA = createStudent("甲");
        var studentB = createStudent("乙");
        var aChinese = createCourse(a.getId(), studentA.getId(), chinese);
        var bChinese = createCourse(b.getId(), studentB.getId(), chinese);
        YearMonth cur = DateTimeUtil.currentMonth();
        YearMonth prev = cur.minusMonths(1);
        YearMonth older = cur.minusMonths(2);

        Lesson m1 = createLesson(a.getId(), aChinese.getId(), "PENDING", prev.atDay(10), false, LocalTime.of(9, 0), MonthUtil.format(prev));
        Lesson m2 = createLesson(a.getId(), aChinese.getId(), "PENDING", prev.atDay(11), false, LocalTime.of(10, 0), MonthUtil.format(prev));
        createLesson(a.getId(), aChinese.getId(), "PENDING", prev.atDay(12), true, LocalTime.of(11, 0), MonthUtil.format(prev));
        createLesson(a.getId(), aChinese.getId(), "COMPLETED", prev.atDay(13), false, LocalTime.of(12, 0), MonthUtil.format(prev));
        createLesson(a.getId(), aChinese.getId(), "PENDING", cur.atDay(1), false, LocalTime.of(9, 0), MonthUtil.format(cur));
        Lesson old = createLesson(a.getId(), aChinese.getId(), "PENDING", older.atDay(14), false, LocalTime.of(9, 0), MonthUtil.format(older));
        Lesson other = createLesson(b.getId(), bChinese.getId(), "PENDING", prev.atDay(10), false, LocalTime.of(9, 0), MonthUtil.format(prev));

        JsonNode data = dataOf(getResult(a.getId(), "/api/workbench/missed-lessons"));
        assertEquals(MonthUtil.format(prev), data.path("month").asText());
        assertEquals(2, data.path("total").asInt());
        assertEquals(m1.getId(), data.path("lessons").get(0).path("lessonId").asLong());
        assertEquals(m2.getId(), data.path("lessons").get(1).path("lessonId").asLong());
        assertFalse(containsId(data.path("lessons"), other.getId()), "跨教师漏点不出现");
        for (JsonNode lesson : data.path("lessons")) {
            assertEquals("PENDING", lesson.path("status").asText());
            assertFalse(lesson.path("pausedPending").asBoolean());
            assertEquals(MonthUtil.format(prev), lesson.path("lessonDate").asText().substring(0, 7));
        }

        JsonNode explicit = dataOf(getResult(a.getId(), "/api/workbench/missed-lessons", "month", MonthUtil.format(prev)));
        assertEquals(2, explicit.path("total").asInt());
        JsonNode current = dataOf(getResult(a.getId(), "/api/workbench/missed-lessons", "month", MonthUtil.format(cur)));
        assertEquals(0, current.path("total").asInt(), "month >= 当前月返回空");
        assertEquals(0, current.path("lessons").size());
        JsonNode olderData = dataOf(getResult(a.getId(), "/api/workbench/missed-lessons", "month", MonthUtil.format(older)));
        assertEquals(1, olderData.path("total").asInt());
        assertEquals(old.getId(), olderData.path("lessons").get(0).path("lessonId").asLong());
    }

    @Test
    void todoCountTracksRefundPendingProcessingAcrossMonths() throws Exception {
        Teacher a = createTeacher("王老师");
        Teacher b = createTeacher("李老师");
        long chinese = subject("语文").getId();
        var studentA = createStudent("甲");
        var studentB = createStudent("乙");
        var aChinese = createCourse(a.getId(), studentA.getId(), chinese);
        var bChinese = createCourse(b.getId(), studentB.getId(), chinese);
        YearMonth cur = DateTimeUtil.currentMonth();
        LocalDate today = DateTimeUtil.today();

        Lesson source = createLesson(a.getId(), aChinese.getId(), "PENDING", today, false, LocalTime.of(9, 0), MonthUtil.format(cur));
        Lesson secondSource = createLesson(a.getId(), aChinese.getId(), "PENDING", today, false, LocalTime.of(10, 0), MonthUtil.format(cur));
        Lesson doneSource = createLesson(a.getId(), aChinese.getId(), "PENDING", today, false, LocalTime.of(11, 0), MonthUtil.format(cur));
        RefundPending pending = createRefundPending(a.getId(), studentA.getId(), source.getId(), MonthUtil.format(cur), "PENDING");
        RefundPending stillPending = createRefundPending(a.getId(), studentA.getId(), secondSource.getId(), MonthUtil.format(cur), "PENDING");
        RefundPending done = createRefundPending(a.getId(), studentA.getId(), doneSource.getId(), MonthUtil.format(cur), "PROCESSED");
        Lesson otherSource = createLesson(b.getId(), bChinese.getId(), "PENDING", today, false, LocalTime.of(9, 0), MonthUtil.format(cur));
        createRefundPending(b.getId(), studentB.getId(), otherSource.getId(), MonthUtil.format(cur), "PENDING");

        JsonNode before = dataOf(getResult(a.getId(), "/api/workbench/overview"));
        assertEquals(2, before.path("stats").path("todoCount").asInt(), "仅 PENDING 待办，跨月不消失");
        assertEquals(2, before.path("todos").size());
        assertFalse(containsId(before.path("todos"), done.getId()), "已处理不进入待办");

        RefundPending toProcess = refundPendingMapper.selectById(pending.getId());
        toProcess.setStatus("PROCESSED");
        refundPendingMapper.updateById(toProcess);

        JsonNode after = dataOf(getResult(a.getId(), "/api/workbench/overview"));
        assertEquals(1, after.path("stats").path("todoCount").asInt(), "处理后从待办消失");
        assertEquals(1, after.path("todos").size());
        assertEquals(stillPending.getId(), after.path("todos").get(0).path("id").asLong());
        assertFalse(containsId(after.path("todos"), pending.getId()));
        assertEquals(before.path("stats").path("todayLessonCount").asInt(),
                after.path("stats").path("todayLessonCount").asInt(), "待办处理不影响今日课表");
    }

    @Test
    void overviewHonorsExplicitDateAndMonthParams() throws Exception {
        Teacher a = createTeacher("王老师");
        long chinese = subject("语文").getId();
        var studentA = createStudent("甲");
        var aChinese = createCourse(a.getId(), studentA.getId(), chinese);
        YearMonth target = YearMonth.of(2026, 7);
        YearMonth prev = target.minusMonths(1);
        LocalDate date = target.atDay(10);

        createLesson(a.getId(), aChinese.getId(), "PENDING", date, false, LocalTime.of(9, 0), MonthUtil.format(target));
        createLesson(a.getId(), aChinese.getId(), "PENDING", prev.atDay(20), false, LocalTime.of(9, 0), MonthUtil.format(prev));

        JsonNode data = dataOf(getResult(a.getId(), "/api/workbench/overview",
                "date", date.toString(), "month", MonthUtil.format(target)));
        assertEquals(date.toString(), data.path("date").asText());
        assertEquals(MonthUtil.format(target), data.path("month").asText());
        assertEquals(1, data.path("todayLessons").size());
        assertEquals(1, data.path("stats").path("monthPendingCount").asInt());
        assertEquals(1, data.path("stats").path("missedCount").asInt(), "漏点数按 month 上一自然月");
        assertFalse(data.path("todayLessons").get(0).path("operable").asBoolean(), "历史月份课次服务端判定只读");
    }

    @Test
    void noTokenReturns401AndInvalidParamsReturn40002() throws Exception {
        long teacherId = createTeacher("参数校验教师").getId();
        for (String path : new String[]{"/api/workbench/overview", "/api/workbench/month-lessons",
                "/api/workbench/missed-lessons"}) {
            MvcResult result = mockMvc.perform(post(path).header("X-Source-Client", "web-admin")).andExpect(status().isUnauthorized()).andReturn();
            assertEquals(40101, jsonOf(result).path("code").asInt());
        }
        assertEquals(40002, jsonOf(getResult(teacherId, "/api/workbench/overview", "date", "2026-13-45"))
                .path("code").asInt());
        assertEquals(40002, jsonOf(getResult(teacherId, "/api/workbench/month-lessons", "month", "2026-13"))
                .path("code").asInt());
        assertEquals(40002, jsonOf(getResult(teacherId, "/api/workbench/missed-lessons", "month", "abc"))
                .path("code").asInt());
    }

    @Test
    void monthAndMissedLessonsPaginateAndWeeklyCountsCoverMonthEnd() throws Exception {
        Teacher a = createTeacher("分页教师");
        long chinese = subject("语文").getId();
        var studentA = createStudent("分页学生");
        var aChinese = createCourse(a.getId(), studentA.getId(), chinese);
        YearMonth prev = DateTimeUtil.currentMonth().minusMonths(1);
        // 周桶需覆盖 29–31 日，取最近的 31 天大月
        while (prev.lengthOfMonth() < 31) {
            prev = prev.minusMonths(1);
        }
        String monthText = MonthUtil.format(prev);
        int[] days = {1, 8, 15, 22, 29, 30, 31};
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < days.length; i++) {
            Lesson lesson = createLesson(a.getId(), aChinese.getId(), "PENDING",
                    prev.atDay(days[i]), false, LocalTime.of(9 + i, 0), monthText);
            ids.add(lesson.getId());
        }

        JsonNode p1 = dataOf(getResult(a.getId(), "/api/workbench/month-lessons",
                "month", monthText, "page", "1", "size", "3"));
        assertEquals(7, p1.path("total").asInt());
        assertEquals(1, p1.path("page").asInt());
        assertEquals(3, p1.path("size").asInt());
        assertEquals(3, p1.path("lessons").size());
        assertEquals(ids.get(0), p1.path("lessons").get(0).path("lessonId").asLong());

        JsonNode p2 = dataOf(getResult(a.getId(), "/api/workbench/month-lessons",
                "month", monthText, "page", "2", "size", "3"));
        JsonNode p3 = dataOf(getResult(a.getId(), "/api/workbench/month-lessons",
                "month", monthText, "page", "3", "size", "3"));
        assertEquals(3, p2.path("lessons").size());
        assertEquals(1, p3.path("lessons").size());
        assertEquals(ids.get(6), p3.path("lessons").get(0).path("lessonId").asLong());
        Set<Long> seen = new HashSet<>();
        for (JsonNode page : List.of(p1, p2, p3)) {
            JsonNode weekly = page.path("weeklyCounts");
            assertEquals(5, weekly.size(), "按 (day-1)/7 分 5 桶，覆盖 29-31 日");
            assertEquals(1, weekly.get(0).asInt());
            assertEquals(1, weekly.get(1).asInt());
            assertEquals(1, weekly.get(2).asInt());
            assertEquals(1, weekly.get(3).asInt());
            assertEquals(3, weekly.get(4).asInt());
            assertEquals(7, page.path("total").asInt(), "翻页不改变总数与周统计");
            for (JsonNode lesson : page.path("lessons")) {
                assertTrue(seen.add(lesson.path("lessonId").asLong()), "跨页无重复");
            }
        }
        assertEquals(7, seen.size(), "跨页无遗漏");
        JsonNode beyond = dataOf(getResult(a.getId(), "/api/workbench/month-lessons",
                "month", monthText, "page", "9", "size", "3"));
        assertEquals(0, beyond.path("lessons").size());
        assertEquals(7, beyond.path("total").asInt());

        JsonNode m1 = dataOf(getResult(a.getId(), "/api/workbench/missed-lessons",
                "month", monthText, "page", "1", "size", "3"));
        JsonNode m3 = dataOf(getResult(a.getId(), "/api/workbench/missed-lessons",
                "month", monthText, "page", "3", "size", "3"));
        assertEquals(7, m1.path("total").asInt());
        assertEquals(3, m1.path("lessons").size());
        assertEquals(1, m3.path("lessons").size());
        assertEquals(ids.get(6), m3.path("lessons").get(0).path("lessonId").asLong());

        assertEquals(40001, jsonOf(getResult(a.getId(), "/api/workbench/month-lessons", "page", "0"))
                .path("code").asInt());
        assertEquals(40001, jsonOf(getResult(a.getId(), "/api/workbench/month-lessons", "size", "101"))
                .path("code").asInt());
        assertEquals(40001, jsonOf(getResult(a.getId(), "/api/workbench/missed-lessons", "size", "0"))
                .path("code").asInt());
    }

    private static boolean containsId(JsonNode array, long id) {
        for (JsonNode node : array) {
            if (node.path("lessonId").asLong() == id || node.path("id").asLong() == id) {
                return true;
            }
        }
        return false;
    }
}
