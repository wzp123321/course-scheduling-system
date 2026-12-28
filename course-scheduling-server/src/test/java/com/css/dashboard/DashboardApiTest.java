package com.css.dashboard;

import com.css.auth.entity.Teacher;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 看板接口（tasks 7.2 / api-contract.md §13.1）。
 */
class DashboardApiTest extends DashboardTestSupport {

    private static final String MONTH = "2026-07";
    private static final String PREV = "2026-06";

    /**
     * 造数：本月活/死/顺延待排、跨学科、跨教师、跨月课次；
     * 已收/未收/已取消/收款日跨月收费单；ACTIVE/PAUSED 学生。
     */
    private long[] seed() {
        Teacher a = createTeacher("王老师");
        Teacher b = createTeacher("李老师");
        long chinese = subject("语文").getId();
        long math = subject("数学").getId();

        var a1 = createStudent("甲", "ACTIVE");
        var a2 = createStudent("乙", "ACTIVE");
        var a3 = createStudent("丙", "PAUSED");
        var b1 = createStudent("丁", "ACTIVE");
        var a1Chinese = createCourse(a.getId(), a1.getId(), chinese);
        createCourse(a.getId(), a1.getId(), math);                 // 跨学科课程，不应重复计在读学生
        var a2Chinese = createCourse(a.getId(), a2.getId(), chinese);
        createCourse(a.getId(), a3.getId(), chinese);              // PAUSED 学生不计在读
        var b1Chinese = createCourse(b.getId(), b1.getId(), chinese);

        // A 本月活记录 4 节：PENDING / COMPLETED / PARTIAL / DEFERRED_PENDING（无日期）
        createLesson(a.getId(), a1Chinese.getId(), "PENDING", LocalDate.of(2026, 7, 2), MONTH);
        createLesson(a.getId(), a1Chinese.getId(), "COMPLETED", LocalDate.of(2026, 7, 3), MONTH);
        createLesson(a.getId(), a2Chinese.getId(), "PARTIAL", LocalDate.of(2026, 7, 4), MONTH);
        createLesson(a.getId(), a1Chinese.getId(), "DEFERRED_PENDING", null, MONTH);
        // 死记录 4 节：均不计入
        createLesson(a.getId(), a1Chinese.getId(), "LEAVE", LocalDate.of(2026, 7, 5), MONTH);
        createLesson(a.getId(), a1Chinese.getId(), "RESCHEDULED", LocalDate.of(2026, 7, 6), MONTH);
        createLesson(a.getId(), a1Chinese.getId(), "CANCELLED", LocalDate.of(2026, 7, 7), MONTH);
        createLesson(a.getId(), a1Chinese.getId(), "DEFERRED_SCHEDULED", LocalDate.of(2026, 7, 8), MONTH);
        // 上月课次不计入本月
        createLesson(a.getId(), a1Chinese.getId(), "PENDING", LocalDate.of(2026, 6, 10), PREV);
        // 跨教师数据
        createLesson(b.getId(), b1Chinese.getId(), "COMPLETED", LocalDate.of(2026, 7, 9), MONTH);

        createBill(a.getId(), a1.getId(), MONTH, 10000, "PAID", LocalDate.of(2026, 7, 10));
        createBill(a.getId(), a2.getId(), MONTH, 5000, "PAID", LocalDate.of(2026, 7, 20));
        createBill(a.getId(), a1.getId(), "2026-08", 7000, "PAID", LocalDate.of(2026, 8, 1)); // 收款日跨月
        createBill(a.getId(), a3.getId(), MONTH, 3000, "UNPAID", null);
        createBill(a.getId(), a3.getId(), PREV, 2000, "CANCELLED", LocalDate.of(2026, 6, 15));
        createBill(a.getId(), a1.getId(), PREV, 9000, "PAID", LocalDate.of(2026, 6, 30));
        createBill(b.getId(), b1.getId(), MONTH, 99999, "PAID", LocalDate.of(2026, 7, 15));
        return new long[]{a.getId(), b.getId()};
    }

    @Test
    void statsMatchesContractMetricsAndIsTeacherScoped() throws Exception {
        long[] ids = seed();
        JsonNode a = dataOf(getResult(ids[0], "/api/dashboard/stats", "month", MONTH));
        assertEquals(MONTH, a.path("month").asText());
        assertEquals(4, a.path("scheduledLessonCount").asInt(), "PENDING/COMPLETED/PARTIAL/DEFERRED_PENDING");
        assertEquals(2, a.path("completedLessonCount").asInt(), "COMPLETED+PARTIAL，死记录不计");
        assertEquals(15000, a.path("actualIncome").asInt(), "仅收款日落在本月且状态 PAID");
        assertEquals(2, a.path("activeStudentCount").asInt(), "跨学科去重、PAUSED 与跨教师不计");

        JsonNode b = dataOf(getResult(ids[1], "/api/dashboard/stats", "month", MONTH));
        assertEquals(1, b.path("scheduledLessonCount").asInt(), "跨教师数据不出现");
        assertEquals(1, b.path("completedLessonCount").asInt());
        assertEquals(99999, b.path("actualIncome").asInt());
        assertEquals(1, b.path("activeStudentCount").asInt());
    }

    @Test
    void emptyMonthReturnsZerosForTeacherWithoutData() throws Exception {
        long teacherId = createTeacher("空数据教师").getId();
        JsonNode data = dataOf(getResult(teacherId, "/api/dashboard/stats", "month", "2025-01"));
        assertEquals(0, data.path("scheduledLessonCount").asInt());
        assertEquals(0, data.path("completedLessonCount").asInt());
        assertEquals(0, data.path("actualIncome").asInt());
        assertEquals(0, data.path("activeStudentCount").asInt());
    }

    @Test
    void missingMonthReturns40001AndInvalidMonthReturns40002() throws Exception {
        long teacherId = createTeacher("参数校验教师").getId();
        assertEquals(40001, jsonOf(getResult(teacherId, "/api/dashboard/stats")).path("code").asInt());
        assertEquals(40002, jsonOf(getResult(teacherId, "/api/dashboard/stats", "month", "2026-13"))
                .path("code").asInt());
        assertEquals(40002, jsonOf(getResult(teacherId, "/api/dashboard/stats", "month", "2026-7"))
                .path("code").asInt());
    }

    @Test
    void statsIsReadOnlyAndIdempotent() throws Exception {
        long[] ids = seed();
        JsonNode first = dataOf(getResult(ids[0], "/api/dashboard/stats", "month", MONTH));
        JsonNode second = dataOf(getResult(ids[0], "/api/dashboard/stats", "month", MONTH));
        assertEquals(first, second, "重复查询幂等且只读");
        assertEquals(4, first.path("scheduledLessonCount").asInt());
        assertTrue(first.path("actualIncome").asInt() >= 0);
    }

    @Test
    void noTokenReturns401() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/dashboard/stats").header("X-Source-Client", "web-admin").param("month", MONTH))
                .andExpect(status().isUnauthorized()).andReturn();
        assertEquals(40101, jsonOf(result).path("code").asInt());
    }
}
