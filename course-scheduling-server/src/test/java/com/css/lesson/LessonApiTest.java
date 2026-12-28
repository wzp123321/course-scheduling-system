package com.css.lesson;

import com.css.auth.entity.Teacher;
import com.css.billing.entity.Bill;
import com.css.common.log.entity.Attachment;
import com.css.common.log.entity.OperationLog;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 课次接口集成测试（tasks 5.1 / 5.2 / 5.3）：列表筛选与死记录默认排除、跨教师隔离、详情字段齐全、
 * 完成 / 部分上课 / 请假合法与非法流转、折价四舍五入到分与单价解析、可操作时间范围。
 */
class LessonApiTest extends LessonTestSupport {

    private Teacher teacherA;
    private Teacher teacherB;
    private Subject chinese;
    private Slot slot;

    @BeforeEach
    void setUp() {
        teacherA = createTeacher("王老师");
        teacherB = createTeacher("李老师");
        chinese = chineseSubject();
        slot = createSlot(teacherA.getId(), "晚辅");
    }

    private record Enrolled(Student student, Course course) {
    }

    private Enrolled enroll(Teacher teacher, String name, Integer unitPrice) {
        Student student = createStudent(name);
        Course course = createCourse(teacher.getId(), student.getId(), chinese.getId());
        if (unitPrice != null) {
            createPrice(student.getId(), chinese.getId(), unitPrice);
        }
        return new Enrolled(student, course);
    }

    private Lesson pendingLesson(Enrolled e, LocalDate date) {
        return newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), date, slot, "PENDING");
    }

    // ================================================================== 5.1 列表

    @Test
    void listSupportsAllFiltersPaginationAndDefaultLiveOnly() throws Exception {
        LocalDate today = DateTimeUtil.today();
        YearMonth current = YearMonth.from(today);
        YearMonth lastMonth = current.minusMonths(1);
        YearMonth twoMonthsAgo = current.minusMonths(2);

        Enrolled zhang = enroll(teacherA, "张三", 20000);
        Enrolled li = enroll(teacherA, "李四", 20000);
        Subject math = createSubject("数学", 2);
        Student wang = createStudent("王五");
        Course wangCourse = createCourse(teacherA.getId(), wang.getId(), math.getId());
        createPrice(wang.getId(), math.getId(), 20000);

        // L1 张三 今天 PENDING（活）
        Lesson l1 = pendingLesson(zhang, today);
        // L2 张三 本月内较早日期 COMPLETED（活）
        LocalDate l2Date = today.getDayOfMonth() >= 2 ? today.minusDays(1) : today;
        Lesson l2 = newLesson(teacherA.getId(), zhang.student().getId(), zhang.course().getId(), l2Date, slot, "COMPLETED");
        // L3 李四 上月 LEAVE（死）
        Lesson l3 = newLesson(teacherA.getId(), li.student().getId(), li.course().getId(), lastMonth.atDay(10), slot, "LEAVE");
        // L4 王五 数学 今天 PENDING（活）
        Lesson l4 = newLesson(teacherA.getId(), wang.getId(), wangCourse.getId(), today, slot, "PENDING");
        // L5 张三 今天 PENDING + pausedPending=true（活，派生暂停待排）
        Lesson l5 = pendingLesson(zhang, today);
        l5.setPausedPending(true);
        lessonMapper.updateById(l5);
        // L6 张三 顺延待排（活，无日期）
        Lesson l6 = newLesson(teacherA.getId(), zhang.student().getId(), zhang.course().getId(), null, null,
                "DEFERRED_PENDING", MonthUtil.format(current));
        // L7 李四 今天 CANCELLED（死）
        Lesson l7 = newLesson(teacherA.getId(), li.student().getId(), li.course().getId(), today, slot, "CANCELLED");
        // L8 李四 两个月前 COMPLETED（活，不在本月）
        Lesson l8 = newLesson(teacherA.getId(), li.student().getId(), li.course().getId(), twoMonthsAgo.atDay(10), slot, "COMPLETED");

        // 默认：仅活记录，共 6 条；死记录 L3/L7 不出现；顺延待排排最后
        JsonNode page = dataOf(getReq(teacherA.getId(), "/api/lessons"));
        assertEquals(6, page.path("total").asInt());
        assertEquals(1, page.path("page").asInt());
        assertEquals(20, page.path("size").asInt());
        assertEquals(6, page.path("list").size());
        List<Long> defaultIds = idsOf(page.path("list"));
        assertTrue(defaultIds.containsAll(List.of(l1.getId(), l2.getId(), l4.getId(), l5.getId(), l6.getId(), l8.getId())));
        assertFalse(defaultIds.contains(l3.getId()));
        assertFalse(defaultIds.contains(l7.getId()));
        assertEquals(l6.getId(), page.path("list").get(5).path("id").asLong(), "无日期的顺延待排应排在最后");
        JsonNode lastItem = page.path("list").get(5);
        assertTrue(lastItem.path("lessonDate").isNull());
        assertEquals("DEFERRED_PENDING", lastItem.path("status").asText());
        assertEquals("顺延待排", lastItem.path("statusLabel").asText());
        assertEquals("张三", lastItem.path("studentName").asText());
        assertEquals("语文", lastItem.path("subjectName").asText());

        // 暂停待排展示：status 仍为 PENDING、pausedPending=true、statusLabel=暂停待排
        JsonNode l5Node = findById(page.path("list"), l5.getId());
        assertEquals("PENDING", l5Node.path("status").asText());
        assertTrue(l5Node.path("pausedPending").asBoolean());
        assertEquals("暂停待排", l5Node.path("statusLabel").asText());

        // includeDead=true：全部 8 条
        JsonNode withDead = dataOf(getReq(teacherA.getId(), "/api/lessons", "includeDead", "true"));
        assertEquals(8, withDead.path("total").asInt());
        assertTrue(idsOf(withDead.path("list")).containsAll(List.of(l3.getId(), l7.getId())));

        // status=LEAVE：即使 includeDead=false 也按 status 精确返回（1 条死记录）
        JsonNode leaveList = dataOf(getReq(teacherA.getId(), "/api/lessons", "status", "LEAVE"));
        assertEquals(1, leaveList.path("total").asInt());
        assertEquals(l3.getId(), leaveList.path("list").get(0).path("id").asLong());
        assertEquals("请假", leaveList.path("list").get(0).path("statusLabel").asText());

        // status=PAUSED_PENDING（派生码）：仅 L5
        JsonNode pausedList = dataOf(getReq(teacherA.getId(), "/api/lessons", "status", "PAUSED_PENDING"));
        assertEquals(1, pausedList.path("total").asInt());
        assertEquals(l5.getId(), pausedList.path("list").get(0).path("id").asLong());

        // status=COMPLETED：L2、L8（2 条，按日期倒序）
        JsonNode completedList = dataOf(getReq(teacherA.getId(), "/api/lessons", "status", "COMPLETED"));
        assertEquals(2, completedList.path("total").asInt());
        assertEquals(List.of(l2.getId(), l8.getId()), idsOf(completedList.path("list")));

        // month=当月：L1/L2/L4/L5（L7 死记录排除；L3 上月、L8 更早、L6 无日期均不命中）
        JsonNode monthList = dataOf(getReq(teacherA.getId(), "/api/lessons", "month", MonthUtil.format(current)));
        assertEquals(4, monthList.path("total").asInt());
        assertEquals(Set.of(l1.getId(), l2.getId(), l4.getId(), l5.getId()), new HashSet<>(idsOf(monthList.path("list"))));
        JsonNode monthWithDead = dataOf(getReq(teacherA.getId(), "/api/lessons",
                "month", MonthUtil.format(current), "includeDead", "true"));
        assertEquals(5, monthWithDead.path("total").asInt());

        // startDate/endDate=今天：L1/L4/L5（若 L2 也是今天则一并命中）
        JsonNode todayList = dataOf(getReq(teacherA.getId(), "/api/lessons",
                "startDate", today.toString(), "endDate", today.toString()));
        Set<Long> expectedToday = new HashSet<>(Set.of(l1.getId(), l4.getId(), l5.getId()));
        if (l2Date.equals(today)) {
            expectedToday.add(l2.getId());
        }
        assertEquals(expectedToday, new HashSet<>(idsOf(todayList.path("list"))));

        // studentId=张三：L1/L2/L5/L6（L5 亦为张三的暂停待排 PENDING）
        JsonNode studentList = dataOf(getReq(teacherA.getId(), "/api/lessons",
                "studentId", String.valueOf(zhang.student().getId())));
        assertEquals(4, studentList.path("total").asInt());
        assertEquals(Set.of(l1.getId(), l2.getId(), l5.getId(), l6.getId()), new HashSet<>(idsOf(studentList.path("list"))));

        // subjectId=数学：仅 L4
        JsonNode subjectList = dataOf(getReq(teacherA.getId(), "/api/lessons",
                "subjectId", String.valueOf(math.getId())));
        assertEquals(1, subjectList.path("total").asInt());
        assertEquals(l4.getId(), subjectList.path("list").get(0).path("id").asLong());

        // keyword=张：张三的 4 条（含暂停待排 L5）
        JsonNode keywordList = dataOf(getReq(teacherA.getId(), "/api/lessons", "keyword", "张"));
        assertEquals(4, keywordList.path("total").asInt());
        assertEquals(Set.of(l1.getId(), l2.getId(), l5.getId(), l6.getId()), new HashSet<>(idsOf(keywordList.path("list"))));

        // 分页形状：page=2&size=2，三页覆盖全部 6 条
        JsonNode page2 = dataOf(getReq(teacherA.getId(), "/api/lessons", "page", "2", "size", "2"));
        assertEquals(6, page2.path("total").asInt());
        assertEquals(2, page2.path("page").asInt());
        assertEquals(2, page2.path("size").asInt());
        assertEquals(2, page2.path("list").size());
        List<Long> allIds = new ArrayList<>();
        for (int p = 1; p <= 3; p++) {
            JsonNode pn = dataOf(getReq(teacherA.getId(), "/api/lessons", "page", String.valueOf(p), "size", "2"));
            allIds.addAll(idsOf(pn.path("list")));
        }
        assertEquals(6, allIds.size());
        assertEquals(new HashSet<>(defaultIds), new HashSet<>(allIds));

        // 非法参数
        assertCode(40001, getReq(teacherA.getId(), "/api/lessons", "status", "UNKNOWN"));
        assertCode(40002, getReq(teacherA.getId(), "/api/lessons", "month", "2026-13"));
        assertCode(40002, getReq(teacherA.getId(), "/api/lessons", "month", "abc"));
        assertCode(40002, getReq(teacherA.getId(), "/api/lessons", "startDate", "2026/01/01"));
        assertCode(40002, getReq(teacherA.getId(), "/api/lessons", "endDate", "2026-02-30"));
        assertCode(40001, getReq(teacherA.getId(), "/api/lessons", "page", "0"));
        assertCode(40001, getReq(teacherA.getId(), "/api/lessons", "size", "0"));
        assertCode(40001, getReq(teacherA.getId(), "/api/lessons", "size", "101"));
    }

    @Test
    void listExcludesAllFourDeadStatusesByDefault() throws Exception {
        Enrolled e = enroll(teacherA, "赵六", 20000);
        LocalDate today = DateTimeUtil.today();
        Lesson deferredScheduled = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), today, slot, "DEFERRED_SCHEDULED");
        Lesson rescheduled = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), today, slot, "RESCHEDULED");
        Lesson leave = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), today, slot, "LEAVE");
        Lesson cancelled = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), today, slot, "CANCELLED");

        JsonNode live = dataOf(getReq(teacherA.getId(), "/api/lessons"));
        assertEquals(0, live.path("total").asInt());

        JsonNode all = dataOf(getReq(teacherA.getId(), "/api/lessons", "includeDead", "true"));
        assertEquals(4, all.path("total").asInt());
        assertEquals(Set.of(deferredScheduled.getId(), rescheduled.getId(), leave.getId(), cancelled.getId()),
                new HashSet<>(idsOf(all.path("list"))));

        // 指定 status 时以 status 为准（不受 includeDead 影响）
        JsonNode cancelledOnly = dataOf(getReq(teacherA.getId(), "/api/lessons", "status", "CANCELLED"));
        assertEquals(1, cancelledOnly.path("total").asInt());
        assertEquals(cancelled.getId(), cancelledOnly.path("list").get(0).path("id").asLong());
        JsonNode rescheduledOnly = dataOf(getReq(teacherA.getId(), "/api/lessons", "status", "RESCHEDULED"));
        assertEquals(rescheduled.getId(), rescheduledOnly.path("list").get(0).path("id").asLong());
        JsonNode deferredScheduledOnly = dataOf(getReq(teacherA.getId(), "/api/lessons", "status", "DEFERRED_SCHEDULED"));
        assertEquals(deferredScheduled.getId(), deferredScheduledOnly.path("list").get(0).path("id").asLong());
    }

    @Test
    void listIsIsolatedAcrossTeachers() throws Exception {
        Enrolled a = enroll(teacherA, "张三", 20000);
        pendingLesson(a, DateTimeUtil.today());
        Enrolled b = enroll(teacherB, "外班学生", 20000);
        newLesson(teacherB.getId(), b.student().getId(), b.course().getId(), DateTimeUtil.today(), null, "PENDING");

        JsonNode bList = dataOf(getReq(teacherB.getId(), "/api/lessons"));
        assertEquals(1, bList.path("total").asInt());
        assertEquals("外班学生", bList.path("list").get(0).path("studentName").asText());

        // 用 A 的学生 ID 查 B 的列表：自然为空
        JsonNode bQueryAStudent = dataOf(getReq(teacherB.getId(), "/api/lessons",
                "studentId", String.valueOf(a.student().getId())));
        assertEquals(0, bQueryAStudent.path("total").asInt());
    }

    // ================================================================== 5.1 详情

    @Test
    void detailReturnsSnapshotNoteAndOperationLogs() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        Lesson lesson = pendingLesson(e, DateTimeUtil.today());
        Attachment attachment = createAttachment(teacherA.getId(), "/uploads/2026/12/a1.png");

        String body = "{\"remark\":\"完成啦\",\"attachmentIds\":[" + attachment.getId() + "],"
                + "\"note\":{\"content\":\"第一章 文言文\",\"homework\":\"练习 1\",\"feedback\":\"不错\"}}";
        assertOk(postReq(teacherA.getId(), SOURCE_WORKBENCH, "/api/lessons/" + lesson.getId() + "/complete", body));

        JsonNode detail = dataOf(getReq(teacherA.getId(), "/api/lessons/" + lesson.getId()));
        assertEquals(lesson.getId(), detail.path("id").asLong());
        assertEquals(e.student().getId(), detail.path("studentId").asLong());
        assertEquals("张三", detail.path("studentName").asText());
        assertEquals(chinese.getId(), detail.path("subjectId").asLong());
        assertEquals("语文", detail.path("subjectName").asText());
        assertEquals(e.course().getId(), detail.path("courseId").asLong());
        assertEquals(DateTimeUtil.today().toString(), detail.path("lessonDate").asText());
        assertEquals(slot.getId(), detail.path("slotId").asLong());
        assertEquals("晚辅", detail.path("slotName").asText());
        assertEquals("19:00", detail.path("slotStart").asText());
        assertEquals("21:00", detail.path("slotEnd").asText());
        assertEquals(120, detail.path("plannedMinutes").asInt());
        assertEquals(120, detail.path("actualMinutes").asInt());
        assertEquals(0, detail.path("shortMinutes").asInt());
        assertEquals("COMPLETED", detail.path("status").asText());
        assertEquals("已完成", detail.path("statusLabel").asText());
        assertFalse(detail.path("pausedPending").asBoolean());
        assertEquals("NEW", detail.path("originType").asText());
        assertEquals("新增排课", detail.path("originTypeLabel").asText());
        assertFalse(detail.path("isMakeup").asBoolean());
        assertTrue(detail.path("originLessonId").isNull());
        assertTrue(detail.path("originLessonDate").isNull());
        assertTrue(detail.path("billId").isNull());
        assertTrue(detail.path("billMonth").isNull());
        assertTrue(detail.path("deductionState").isNull());
        assertTrue(detail.path("deductionStateLabel").isNull());
        assertEquals(0, detail.path("deductionAmount").asInt());
        assertEquals("", detail.path("remark").asText());
        assertTrue(detail.path("hasNote").asBoolean());
        assertFalse(detail.path("createdAt").isNull());
        assertFalse(detail.path("updatedAt").isNull());

        // note 内嵌
        JsonNode note = detail.path("note");
        assertEquals(lesson.getId(), note.path("lessonId").asLong());
        assertEquals("第一章 文言文", note.path("content").asText());
        assertEquals("练习 1", note.path("homework").asText());
        assertEquals("不错", note.path("feedback").asText());

        // operationLogs 内嵌（倒序）
        JsonNode logs = detail.path("operationLogs");
        assertEquals(1, logs.size());
        JsonNode log = logs.get(0);
        assertEquals("LESSON", log.path("objectType").asText());
        assertEquals("课次", log.path("objectTypeLabel").asText());
        assertEquals(lesson.getId(), log.path("objectId").asLong());
        assertEquals("LESSON_COMPLETE", log.path("action").asText());
        assertEquals("完成", log.path("actionLabel").asText());
        assertEquals("PENDING", log.path("fromStatus").asText());
        assertEquals("待上课", log.path("fromStatusLabel").asText());
        assertEquals("COMPLETED", log.path("toStatus").asText());
        assertEquals("已完成", log.path("toStatusLabel").asText());
        assertEquals("完成啦", log.path("remark").asText());
        assertEquals(120, log.path("extra").path("actualMinutes").asInt());
        assertEquals(1, log.path("attachments").size());
        assertEquals(attachment.getId().longValue(), log.path("attachments").get(0).path("id").asLong());
        assertEquals("/uploads/2026/12/a1.png", log.path("attachments").get(0).path("url").asText());
        assertEquals(teacherA.getId(), log.path("actorId").asLong());
        assertEquals("王老师", log.path("actorName").asText());
        assertEquals("web-workbench", log.path("sourceClient").asText());
        assertEquals("Web 工作台", log.path("sourceClientLabel").asText());
        assertFalse(log.path("createdAt").isNull());
    }

    @Test
    void detailOfDeferredLessonExposesOriginInfo() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        LocalDate today = DateTimeUtil.today();
        Lesson lesson = pendingLesson(e, today);
        Bill bill = createBill(teacherA.getId(), e.student().getId(), MonthUtil.format(YearMonth.from(today)), "UNPAID");
        lesson.setBillId(bill.getId());
        lessonMapper.updateById(lesson);

        JsonNode action = dataOf(postReq(teacherA.getId(), "/api/lessons/" + lesson.getId() + "/leave",
                "{\"reasonType\":\"ILLNESS\",\"reasonDetail\":\"感冒发烧\",\"remark\":\"生病\"}"));
        long deferredId = action.path("deferredLessonId").asLong();
        assertTrue(deferredId > 0);

        JsonNode deferred = dataOf(getReq(teacherA.getId(), "/api/lessons/" + deferredId));
        assertTrue(deferred.path("lessonDate").isNull());
        assertEquals("DEFERRED_PENDING", deferred.path("status").asText());
        assertEquals("顺延待排", deferred.path("statusLabel").asText());
        assertEquals("DEFER", deferred.path("originType").asText());
        assertEquals("顺延待排", deferred.path("originTypeLabel").asText());
        assertFalse(deferred.path("isMakeup").asBoolean());
        assertEquals(lesson.getId(), deferred.path("originLessonId").asLong());
        assertEquals(today.toString(), deferred.path("originLessonDate").asText());
        assertEquals(bill.getId(), deferred.path("billId").asLong());
        assertEquals(MonthUtil.format(YearMonth.from(today)), deferred.path("billMonth").asText());
        assertEquals("晚辅", deferred.path("slotName").asText());
        assertEquals(120, deferred.path("plannedMinutes").asInt());
        assertEquals("语文", deferred.path("subjectName").asText());
        assertEquals("DEFER", deferred.path("originType").asText());
        assertEquals(1, deferred.path("operationLogs").size());
        assertEquals("LESSON_DEFER_PENDING", deferred.path("operationLogs").get(0).path("action").asText());
        assertTrue(deferred.path("operationLogs").get(0).path("fromStatus").isNull());
        assertEquals("DEFERRED_PENDING", deferred.path("operationLogs").get(0).path("toStatus").asText());
    }

    @Test
    void detailRejectsNonOwnerAndMissingLesson() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        Lesson lesson = pendingLesson(e, DateTimeUtil.today());

        assertOk(getReq(teacherA.getId(), "/api/lessons/" + lesson.getId()));
        assertCode(40401, getReq(teacherB.getId(), "/api/lessons/" + lesson.getId()));
        assertCode(40401, getReq(teacherA.getId(), "/api/lessons/99999999"));
    }

    // ================================================================== 5.2 / 5.3 完成

    @Test
    void completePendingLessonWritesFieldsNoteAndLog() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        Lesson lesson = pendingLesson(e, DateTimeUtil.today());
        Attachment attachment = createAttachment(teacherA.getId(), "/uploads/2026/12/done.png");

        String body = "{\"remark\":\"按时完成\",\"attachmentIds\":[" + attachment.getId() + "]}";
        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_WORKBENCH, "/api/lessons/" + lesson.getId() + "/complete", body));
        assertTrue(action.path("deferredLessonId").isNull());
        assertTrue(action.path("cancelledDeferredLessonId").isNull());
        assertEquals("COMPLETED", action.path("lesson").path("status").asText());
        assertEquals(120, action.path("lesson").path("actualMinutes").asInt());
        assertEquals(0, action.path("lesson").path("shortMinutes").asInt());
        assertTrue(action.path("lesson").path("deductionState").isNull());
        assertEquals(0, action.path("lesson").path("deductionAmount").asInt());
        assertFalse(action.path("lesson").path("hasNote").asBoolean());
        assertTrue(action.path("lesson").path("note").isNull());

        Lesson db = reload(lesson.getId());
        assertEquals("COMPLETED", db.getStatus());
        assertEquals(120, db.getActualMinutes());
        assertEquals(0, db.getShortMinutes());
        assertNull(db.getDeductionState());
        assertEquals(0, db.getDeductionAmount());

        OperationLog log = singleLog(lesson.getId(), "LESSON_COMPLETE");
        assertEquals("PENDING", log.getFromStatus());
        assertEquals("COMPLETED", log.getToStatus());
        assertEquals("按时完成", log.getRemark());
        assertEquals("{\"actualMinutes\":120}", log.getExtra());
        assertEquals("web-workbench", log.getSourceClient());
        assertEquals(e.student().getId(), log.getStudentId());
        assertEquals(teacherA.getId(), log.getActorId());
        Attachment bound = attachmentMapper.selectById(attachment.getId());
        assertEquals(log.getId(), bound.getLogId());

        // 已完成课次再次完成 → 42201
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + lesson.getId() + "/complete", "{}"));
        assertEquals(1, logsOf(lesson.getId()).size());
    }

    @Test
    void completeAllowsEmptyBodyAndLastMonthCatchUp() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        LocalDate today = DateTimeUtil.today();
        YearMonth current = YearMonth.from(today);

        // 空请求体（字段全可选）
        Lesson todayLesson = pendingLesson(e, today);
        JsonNode action = dataOf(postReq(teacherA.getId(), "/api/lessons/" + todayLesson.getId() + "/complete", null));
        assertEquals("COMPLETED", action.path("lesson").path("status").asText());

        // 上月漏点入口放行（服务端仅按日期规则放行，来源端可为 web-workbench）
        Lesson lastMonthLesson = pendingLesson(e, current.minusMonths(1).atDay(15));
        assertOk(postReq(teacherA.getId(), SOURCE_WORKBENCH, "/api/lessons/" + lastMonthLesson.getId() + "/complete", "{\"remark\":\"补点\"}"));
        assertEquals("COMPLETED", reload(lastMonthLesson.getId()).getStatus());
        assertEquals("web-workbench", singleLog(lastMonthLesson.getId(), "LESSON_COMPLETE").getSourceClient());

        // 本月内较早日期（月初）允许
        Lesson firstDayLesson = pendingLesson(e, current.atDay(1));
        assertOk(postReq(teacherA.getId(), "/api/lessons/" + firstDayLesson.getId() + "/complete", "{}"));
        assertEquals("COMPLETED", reload(firstDayLesson.getId()).getStatus());
    }

    @Test
    void completeRejectsPausedFutureAndOlderMonths() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        LocalDate today = DateTimeUtil.today();
        YearMonth current = YearMonth.from(today);

        // 暂停待排 → 42201
        Lesson paused = pendingLesson(e, today);
        paused.setPausedPending(true);
        lessonMapper.updateById(paused);
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + paused.getId() + "/complete", "{}"));
        assertEquals("PENDING", reload(paused.getId()).getStatus());
        assertTrue(reload(paused.getId()).getPausedPending());

        // 未来日期 → 42202
        Lesson future = pendingLesson(e, today.plusDays(1));
        assertCode(42202, postReq(teacherA.getId(), "/api/lessons/" + future.getId() + "/complete", "{}"));
        assertEquals("PENDING", reload(future.getId()).getStatus());

        // 更早月份（上上月）→ 42202
        Lesson tooOld = pendingLesson(e, current.minusMonths(2).atDay(10));
        assertCode(42202, postReq(teacherA.getId(), "/api/lessons/" + tooOld.getId() + "/complete", "{}"));
        assertEquals("PENDING", reload(tooOld.getId()).getStatus());

        // 非待上课状态 → 42201
        Lesson completed = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), today, slot, "COMPLETED");
        Lesson partial = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), today, slot, "PARTIAL");
        Lesson leave = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), today, slot, "LEAVE");
        Lesson deferred = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), null, slot, "DEFERRED_PENDING", MonthUtil.format(current));
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + completed.getId() + "/complete", "{}"));
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + partial.getId() + "/complete", "{}"));
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + leave.getId() + "/complete", "{}"));
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + deferred.getId() + "/complete", "{}"));

        // 不存在 / 非本人 → 40401
        assertCode(40401, postReq(teacherA.getId(), "/api/lessons/99999999/complete", "{}"));
        Lesson others = pendingLesson(e, today);
        assertCode(40401, postReq(teacherB.getId(), "/api/lessons/" + others.getId() + "/complete", "{}"));
        assertEquals("PENDING", reload(others.getId()).getStatus());
        // 上述拒绝均不应留下操作记录
        assertEquals(0, logsOf(paused.getId()).size());
        assertEquals(0, logsOf(future.getId()).size());
        assertEquals(0, logsOf(others.getId()).size());
    }

    // ================================================================== 5.2 部分上课

    @Test
    void partialComputesShortMinutesAndDeductionRoundedToCent() throws Exception {
        Enrolled zhang = enroll(teacherA, "张三", 20000);
        Lesson lesson = pendingLesson(zhang, DateTimeUtil.today());

        // 计划 120 分钟、实上 30 分钟、单价 200 元 → 少上 90 分钟、折价 15000 分
        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_WORKBENCH, "/api/lessons/" + lesson.getId() + "/partial",
                "{\"actualMinutes\":30,\"remark\":\"只上了半小时\"}"));
        assertTrue(action.path("deferredLessonId").isNull());
        assertEquals("PARTIAL", action.path("lesson").path("status").asText());
        assertEquals("部分上课", action.path("lesson").path("statusLabel").asText());
        assertEquals(30, action.path("lesson").path("actualMinutes").asInt());
        assertEquals(90, action.path("lesson").path("shortMinutes").asInt());
        assertEquals(15000, action.path("lesson").path("deductionAmount").asInt());
        assertEquals("PENDING", action.path("lesson").path("deductionState").asText());
        assertEquals("待入账", action.path("lesson").path("deductionStateLabel").asText());

        Lesson db = reload(lesson.getId());
        assertEquals("PARTIAL", db.getStatus());
        assertEquals(30, db.getActualMinutes());
        assertEquals(90, db.getShortMinutes());
        assertEquals(15000, db.getDeductionAmount());
        assertEquals("PENDING", db.getDeductionState());

        OperationLog log = singleLog(lesson.getId(), "LESSON_PARTIAL");
        assertEquals("PENDING", log.getFromStatus());
        assertEquals("PARTIAL", log.getToStatus());
        assertEquals("只上了半小时", log.getRemark());
        JsonNode extra = objectMapper.readTree(log.getExtra());
        assertEquals(30, extra.path("actualMinutes").asInt());
        assertEquals(90, extra.path("shortMinutes").asInt());
        assertEquals(15000, extra.path("deductionAmount").asInt());

        // 恰好 .5 分进位：单价 20002 分、实上 90 分钟 → 少上 30 分钟 → 30/120×20002 = 5000.5 → 5001
        Enrolled half = enroll(teacherA, "李四", 20002);
        Lesson halfLesson = pendingLesson(half, DateTimeUtil.today());
        JsonNode halfAction = dataOf(postReq(teacherA.getId(), "/api/lessons/" + halfLesson.getId() + "/partial",
                "{\"actualMinutes\":90}"));
        assertEquals(30, halfAction.path("lesson").path("shortMinutes").asInt());
        assertEquals(5001, halfAction.path("lesson").path("deductionAmount").asInt());
        assertEquals("PENDING", halfAction.path("lesson").path("deductionState").asText());
    }

    @Test
    void partialValidatesActualMinutesAndStateAndTimeRange() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        LocalDate today = DateTimeUtil.today();
        Lesson lesson = pendingLesson(e, today);
        String path = "/api/lessons/" + lesson.getId() + "/partial";

        // 实上时长越界 / 缺失 → 40001
        assertCode(40001, postReq(teacherA.getId(), path, "{\"actualMinutes\":120}"));
        assertCode(40001, postReq(teacherA.getId(), path, "{\"actualMinutes\":121}"));
        assertCode(40001, postReq(teacherA.getId(), path, "{\"actualMinutes\":0}"));
        assertCode(40001, postReq(teacherA.getId(), path, "{\"actualMinutes\":-5}"));
        assertCode(40001, postReq(teacherA.getId(), path, "{}"));
        assertCode(40001, postReq(teacherA.getId(), path, null));
        assertEquals("PENDING", reload(lesson.getId()).getStatus());
        assertEquals(0, logsOf(lesson.getId()).size());

        // 未来日期 → 42202（即使实上时长合法）
        Lesson future = pendingLesson(e, today.plusDays(1));
        assertCode(42202, postReq(teacherA.getId(), "/api/lessons/" + future.getId() + "/partial", "{\"actualMinutes\":30}"));
        assertEquals("PENDING", reload(future.getId()).getStatus());

        // 暂停待排 → 42201
        Lesson paused = pendingLesson(e, today);
        paused.setPausedPending(true);
        lessonMapper.updateById(paused);
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + paused.getId() + "/partial", "{\"actualMinutes\":30}"));

        // 已部分上课再部分上课 → 42201
        assertOk(postReq(teacherA.getId(), path, "{\"actualMinutes\":60}"));
        assertCode(42201, postReq(teacherA.getId(), path, "{\"actualMinutes\":30}"));

        // 非本人 → 40401
        Lesson others = pendingLesson(e, today);
        assertCode(40401, postReq(teacherB.getId(), "/api/lessons/" + others.getId() + "/partial", "{\"actualMinutes\":30}"));
    }

    @Test
    void partialUsesBillItemSnapshotWhenBilledAndStudentPriceWhenUnbilled() throws Exception {
        LocalDate today = DateTimeUtil.today();
        String month = MonthUtil.format(YearMonth.from(today));

        // 已计费：取收费单该学科 NORMAL 明细行单价快照（20000），而非当前 student_price（30000）
        Enrolled billed = enroll(teacherA, "张三", 30000);
        Bill bill = createBill(teacherA.getId(), billed.student().getId(), month, "UNPAID");
        createBillItem(bill.getId(), chinese.getId(), "NORMAL", month, 20000);
        Lesson billedLesson = pendingLesson(billed, today);
        billedLesson.setBillId(bill.getId());
        lessonMapper.updateById(billedLesson);
        JsonNode billedAction = dataOf(postReq(teacherA.getId(), "/api/lessons/" + billedLesson.getId() + "/partial",
                "{\"actualMinutes\":30}"));
        assertEquals(15000, billedAction.path("lesson").path("deductionAmount").asInt());
        assertEquals("PENDING", billedAction.path("lesson").path("deductionState").asText());

        // 已计费：无 NORMAL 行时取该单该学科任一行（PRIOR_MONTH 18000）→ 60/120×18000 = 9000
        Enrolled prior = enroll(teacherA, "李四", 30000);
        Bill bill2 = createBill(teacherA.getId(), prior.student().getId(), month, "UNPAID");
        createBillItem(bill2.getId(), chinese.getId(), "PRIOR_MONTH", MonthUtil.format(YearMonth.from(today).minusMonths(1)), 18000);
        Lesson priorLesson = pendingLesson(prior, today);
        priorLesson.setBillId(bill2.getId());
        lessonMapper.updateById(priorLesson);
        JsonNode priorAction = dataOf(postReq(teacherA.getId(), "/api/lessons/" + priorLesson.getId() + "/partial",
                "{\"actualMinutes\":60}"));
        assertEquals(9000, priorAction.path("lesson").path("deductionAmount").asInt());

        // 已计费但该收费单无该学科明细 → 42210
        Enrolled noItem = enroll(teacherA, "王五", 30000);
        Bill bill3 = createBill(teacherA.getId(), noItem.student().getId(), month, "UNPAID");
        Lesson noItemLesson = pendingLesson(noItem, today);
        noItemLesson.setBillId(bill3.getId());
        lessonMapper.updateById(noItemLesson);
        assertCode(42210, postReq(teacherA.getId(), "/api/lessons/" + noItemLesson.getId() + "/partial", "{\"actualMinutes\":30}"));
        assertEquals("PENDING", reload(noItemLesson.getId()).getStatus());

        // 未计费且无 student_price → 42210
        Enrolled noPrice = enroll(teacherA, "赵六", null);
        Lesson noPriceLesson = pendingLesson(noPrice, today);
        assertCode(42210, postReq(teacherA.getId(), "/api/lessons/" + noPriceLesson.getId() + "/partial", "{\"actualMinutes\":30}"));
        assertEquals("PENDING", reload(noPriceLesson.getId()).getStatus());
        assertNull(reload(noPriceLesson.getId()).getDeductionState());
    }

    // ================================================================== 5.2 请假

    @Test
    void leaveMarksOriginalAndCreatesDeferredKeepingLiveUnique() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        LocalDate today = DateTimeUtil.today();
        String month = MonthUtil.format(YearMonth.from(today));
        Bill bill = createBill(teacherA.getId(), e.student().getId(), month, "UNPAID");
        Lesson lesson = pendingLesson(e, today);
        lesson.setBillId(bill.getId());
        lessonMapper.updateById(lesson);
        Attachment attachment = createAttachment(teacherA.getId(), "/uploads/2026/12/leave.png");

        assertEquals(1, countLiveLessons(e.student().getId()));

        String body = "{\"reasonType\":\"ILLNESS\",\"reasonDetail\":\"感冒发烧需要休息\",\"remark\":\"生病请假\",\"attachmentIds\":[" + attachment.getId() + "]}";
        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_WORKBENCH, "/api/lessons/" + lesson.getId() + "/leave", body));
        long deferredId = action.path("deferredLessonId").asLong();
        assertTrue(deferredId > 0);
        assertTrue(action.path("cancelledDeferredLessonId").isNull());
        assertEquals("LEAVE", action.path("lesson").path("status").asText());
        assertEquals("请假", action.path("lesson").path("statusLabel").asText());
        assertTrue(action.path("lesson").path("actualMinutes").isNull());
        assertEquals(0, action.path("lesson").path("shortMinutes").asInt());
        assertTrue(action.path("lesson").path("deductionState").isNull());
        assertEquals(0, action.path("lesson").path("deductionAmount").asInt());

        // 原课次落库：LEAVE 留痕，不计入进度
        Lesson original = reload(lesson.getId());
        assertEquals("LEAVE", original.getStatus());
        assertNull(original.getActualMinutes());
        assertEquals(0, original.getShortMinutes());
        assertNull(original.getDeductionState());
        assertEquals(0, original.getDeductionAmount());
        assertEquals(bill.getId(), original.getBillId());

        // 新顺延待排记录：继承 bill_id / origin_lesson_id / 快照 / belong_month
        Lesson deferred = reload(deferredId);
        assertNotNull(deferred);
        assertEquals("DEFERRED_PENDING", deferred.getStatus());
        assertNull(deferred.getLessonDate());
        assertEquals(teacherA.getId(), deferred.getTeacherId());
        assertEquals(e.student().getId(), deferred.getStudentId());
        assertEquals(e.course().getId(), deferred.getCourseId());
        assertEquals(slot.getId(), deferred.getSlotId());
        assertEquals("晚辅", deferred.getSlotName());
        assertEquals(slot.getStartTime(), deferred.getSlotStart());
        assertEquals(slot.getEndTime(), deferred.getSlotEnd());
        assertEquals(120, deferred.getPlannedMinutes());
        assertEquals(bill.getId(), deferred.getBillId());
        assertEquals("DEFER", deferred.getOriginType());
        assertEquals(lesson.getId(), deferred.getOriginLessonId());
        assertFalse(deferred.getPausedPending());
        assertNull(deferred.getDeductionState());
        assertEquals(0, deferred.getDeductionAmount());
        assertEquals(original.getBelongMonth(), deferred.getBelongMonth());
        assertEquals("", deferred.getRemark());

        // 活记录唯一：请假前 1 条活记录，请假后原课次转 LEAVE、新增 1 条 DEFERRED_PENDING → 仍为 1 条
        assertEquals(1, countLiveLessons(e.student().getId()));

        // 操作记录：原 LESSON_LEAVE（备注/附件绑定此条）+ 新 LESSON_DEFER_PENDING
        OperationLog leaveLog = singleLog(lesson.getId(), "LESSON_LEAVE");
        assertEquals("PENDING", leaveLog.getFromStatus());
        assertEquals("LEAVE", leaveLog.getToStatus());
        assertEquals("生病请假", leaveLog.getRemark());
        assertEquals(leaveLog.getId(), attachmentMapper.selectById(attachment.getId()).getLogId());
        assertEquals("web-workbench", leaveLog.getSourceClient());

        OperationLog deferLog = singleLog(deferredId, "LESSON_DEFER_PENDING");
        assertNull(deferLog.getFromStatus());
        assertEquals("DEFERRED_PENDING", deferLog.getToStatus());
        assertEquals("由课次 " + lesson.getId() + " 请假生成", deferLog.getRemark());
        assertEquals(e.student().getId(), deferLog.getStudentId());

        // 原课次已非待上课 → 42201
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + lesson.getId() + "/leave", "{}"));
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + deferredId + "/leave", "{}"));
    }

    @Test
    void leaveRejectsPausedFutureAndNonOwner() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        LocalDate today = DateTimeUtil.today();
        YearMonth current = YearMonth.from(today);

        Lesson paused = pendingLesson(e, today);
        paused.setPausedPending(true);
        lessonMapper.updateById(paused);
        assertCode(42201, postReq(teacherA.getId(), "/api/lessons/" + paused.getId() + "/leave", "{}"));

        Lesson future = pendingLesson(e, today.plusDays(1));
        assertCode(42202, postReq(teacherA.getId(), "/api/lessons/" + future.getId() + "/leave", "{}"));
        assertEquals("PENDING", reload(future.getId()).getStatus());

        Lesson tooOld = pendingLesson(e, current.minusMonths(2).atDay(5));
        assertCode(42202, postReq(teacherA.getId(), "/api/lessons/" + tooOld.getId() + "/leave", "{}"));

        Lesson lesson = pendingLesson(e, today);
        assertCode(40401, postReq(teacherB.getId(), "/api/lessons/" + lesson.getId() + "/leave", "{}"));
        assertCode(40401, postReq(teacherA.getId(), "/api/lessons/99999999/leave", "{}"));
        assertEquals("PENDING", reload(lesson.getId()).getStatus());

        // 上月漏点入口放行请假
        Lesson lastMonth = pendingLesson(e, current.minusMonths(1).atDay(20));
        assertOk(postReq(teacherA.getId(), "/api/lessons/" + lastMonth.getId() + "/leave",
                "{\"reasonType\":\"ILLNESS\",\"reasonDetail\":\"身体不适\"}"));
        assertEquals("LEAVE", reload(lastMonth.getId()).getStatus());
    }

    private JsonNode findById(JsonNode array, long id) {
        for (JsonNode node : array) {
            if (node.path("id").asLong() == id) {
                return node;
            }
        }
        throw new AssertionError("列表中未找到课次 id=" + id);
    }
}
