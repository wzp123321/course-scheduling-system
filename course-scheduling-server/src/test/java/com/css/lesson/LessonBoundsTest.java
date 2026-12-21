package com.css.lesson;

import com.css.auth.entity.Teacher;
import com.css.common.util.DateTimeUtil;
import com.css.lesson.entity.Lesson;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 课次查询/部分上课边界补测（api-contract §7.1 / §7.3.2）：
 * 起止日期倒置 40001、日期闭区间与越界分页、派生状态筛选；
 * 部分上课实上时长最小合法值 1 与最大合法值（计划时长 - 1）及折价四舍五入。
 */
class LessonBoundsTest extends LessonTestSupport {

    private Teacher teacher;
    private Subject chinese;
    private Slot slot;

    @BeforeEach
    void setUp() {
        teacher = createTeacher("边界老师");
        chinese = chineseSubject();
        slot = createSlot(teacher.getId(), "晚辅");
    }

    private record Enrolled(Student student, Course course) {
    }

    private Enrolled enroll(String name, int unitPrice) {
        Student student = createStudent(name);
        Course course = createCourse(teacher.getId(), student.getId(), chinese.getId());
        createPrice(student.getId(), chinese.getId(), unitPrice);
        return new Enrolled(student, course);
    }

    @Test
    void listRejectsInvertedDateRangeAndAppliesInclusiveDatesAndPageBoundary() throws Exception {
        Enrolled e = enroll("张三", 20000);
        YearMonth current = DateTimeUtil.currentMonth();
        Lesson first = newLesson(teacher.getId(), e.student().getId(), e.course().getId(),
                current.atDay(1), slot, "PENDING");
        Lesson second = newLesson(teacher.getId(), e.student().getId(), e.course().getId(),
                current.atDay(2), slot, "PENDING");

        // 开始日期晚于结束日期 → 40001（字段 startDate）
        assertCode(40001, getReq(teacher.getId(), "/api/lessons",
                "startDate", current.atDay(2).toString(), "endDate", current.atDay(1).toString()));

        // 单日闭区间
        JsonNode singleDay = dataOf(getReq(teacher.getId(), "/api/lessons",
                "startDate", current.atDay(2).toString(), "endDate", current.atDay(2).toString()));
        assertEquals(1, singleDay.path("total").asInt());
        assertEquals(second.getId(), singleDay.path("list").get(0).path("id").asLong());

        // 两端闭区间：包含起止当天
        JsonNode range = dataOf(getReq(teacher.getId(), "/api/lessons",
                "startDate", current.atDay(1).toString(), "endDate", current.atDay(2).toString()));
        assertEquals(2, range.path("total").asInt());

        // 越界分页：list 为空但 total 与分页参数回显不变
        JsonNode farPage = dataOf(getReq(teacher.getId(), "/api/lessons", "page", "99", "size", "100"));
        assertEquals(2, farPage.path("total").asInt());
        assertEquals(99, farPage.path("page").asInt());
        assertEquals(100, farPage.path("size").asInt());
        assertEquals(0, farPage.path("list").size());

        // 派生状态 PAUSED_PENDING：无暂停待排课次时应为空
        JsonNode pausedNone = dataOf(getReq(teacher.getId(), "/api/lessons", "status", "PAUSED_PENDING"));
        assertEquals(0, pausedNone.path("total").asInt());

        // 验证两条课次仍为 PENDING（查询不改变数据）
        assertEquals("PENDING", reload(first.getId()).getStatus());
        assertEquals("PENDING", reload(second.getId()).getStatus());
    }

    @Test
    void partialAcceptsMinimumAndOneMinuteLessThanPlannedWithHalfUpRounding() throws Exception {
        Enrolled e = enroll("李四", 20000);
        Lesson minLesson = newLesson(teacher.getId(), e.student().getId(), e.course().getId(),
                DateTimeUtil.today(), slot, "PENDING");
        Lesson maxLesson = newLesson(teacher.getId(), e.student().getId(), e.course().getId(),
                DateTimeUtil.today(), slot, "PENDING");

        // 计划 120 分钟、实上 1 分钟：少上 119，折价 119/120 × 20000 = 19833.33 → 19833
        JsonNode minData = dataOf(postReq(teacher.getId(),
                "/api/lessons/" + minLesson.getId() + "/partial", "{\"actualMinutes\":1}"));
        assertEquals("PARTIAL", minData.path("lesson").path("status").asText());
        assertEquals(1, minData.path("lesson").path("actualMinutes").asInt());
        assertEquals(119, minData.path("lesson").path("shortMinutes").asInt());
        assertEquals(19833, minData.path("lesson").path("deductionAmount").asInt());
        assertEquals("PENDING", minData.path("lesson").path("deductionState").asText());

        // 计划 120 分钟、实上 119 分钟：少上 1，折价 1/120 × 20000 = 166.67 → 167
        JsonNode maxData = dataOf(postReq(teacher.getId(),
                "/api/lessons/" + maxLesson.getId() + "/partial", "{\"actualMinutes\":119}"));
        assertEquals("PARTIAL", maxData.path("lesson").path("status").asText());
        assertEquals(119, maxData.path("lesson").path("actualMinutes").asInt());
        assertEquals(1, maxData.path("lesson").path("shortMinutes").asInt());
        assertEquals(167, maxData.path("lesson").path("deductionAmount").asInt());

        assertEquals(119, reload(minLesson.getId()).getShortMinutes());
        assertEquals(19833, reload(minLesson.getId()).getDeductionAmount());
        assertEquals(1, reload(maxLesson.getId()).getShortMinutes());
        assertEquals(167, reload(maxLesson.getId()).getDeductionAmount());
    }
}
