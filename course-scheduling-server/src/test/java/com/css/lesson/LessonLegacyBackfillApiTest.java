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

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 管理端历史遗留待上课入口与补录接口集成测试。
 */
class LessonLegacyBackfillApiTest extends LessonTestSupport {

    private Teacher teacherA;
    private Teacher teacherB;
    private Subject chinese;
    private Subject math;
    private Slot slotA;
    private Slot slotB;

    @BeforeEach
    void setUp() {
        teacherA = createTeacher("王老师");
        teacherB = createTeacher("李老师");
        chinese = chineseSubject();
        math = createSubject("数学", 2);
        slotA = createSlot(teacherA.getId(), "晚辅");
        slotB = createSlot(teacherB.getId(), "晚辅");
    }

    private record Enrolled(Student student, Course course) {
    }

    private Enrolled enroll(Teacher teacher, String name, Subject subject, Integer unitPrice) {
        Student student = createStudent(name);
        Course course = createCourse(teacher.getId(), student.getId(), subject.getId());
        if (unitPrice != null) {
            createPrice(student.getId(), subject.getId(), unitPrice);
        }
        return new Enrolled(student, course);
    }

    private Lesson pending(Enrolled e, LocalDate date) {
        return newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), date, slotA, "PENDING");
    }

    private JsonNode adminList(long teacherId, String body) throws Exception {
        return dataOf(postReq(teacherId, SOURCE_ADMIN, "/api/lessons/legacy-pending", body));
    }

    @Test
    void legacyListOnlyReturnsEligibleLessonsAndSupportsFiltersAndPagination() throws Exception {
        LocalDate today = DateTimeUtil.today();
        YearMonth current = YearMonth.from(today);
        Enrolled zhang = enroll(teacherA, "张三", chinese, 20000);
        Enrolled li = enroll(teacherA, "李四", math, 20000);

        Lesson old1 = pending(zhang, current.minusMonths(2).atDay(3));
        Lesson old2 = pending(li, current.minusMonths(3).atDay(15));
        Lesson old3 = pending(zhang, current.minusMonths(4).atDay(20));

        Lesson paused = pending(zhang, current.minusMonths(2).atDay(5));
        paused.setPausedPending(true);
        lessonMapper.updateById(paused);
        pending(zhang, current.minusMonths(1).atDay(10));
        pending(zhang, today);
        pending(zhang, today.plusDays(1));
        newLesson(teacherA.getId(), li.student().getId(), li.course().getId(),
                current.minusMonths(2).atDay(7), slotA, "COMPLETED");

        Student otherStudent = createStudent("王五");
        Course otherCourse = createCourse(teacherB.getId(), otherStudent.getId(), math.getId());
        newLesson(teacherB.getId(), otherStudent.getId(), otherCourse.getId(),
                current.minusMonths(2).atDay(3), slotB, "PENDING");

        JsonNode all = adminList(teacherA.getId(), "{}");
        assertEquals(3, all.path("total").asInt());
        assertEquals(List.of(old3.getId(), old2.getId(), old1.getId()), idsOf(all.path("list")));

        JsonNode firstPage = adminList(teacherA.getId(), "{\"page\":1,\"size\":2}");
        assertEquals(3, firstPage.path("total").asInt());
        assertEquals(2, firstPage.path("list").size());
        assertEquals(List.of(old3.getId(), old2.getId()), idsOf(firstPage.path("list")));

        JsonNode secondPage = adminList(teacherA.getId(), "{\"page\":2,\"size\":2}");
        assertEquals(1, secondPage.path("list").size());
        assertEquals(List.of(old1.getId()), idsOf(secondPage.path("list")));

        JsonNode byStudent = adminList(teacherA.getId(), "{\"studentId\":" + zhang.student().getId() + "}");
        assertEquals(2, byStudent.path("total").asInt());
        assertEquals(List.of(old3.getId(), old1.getId()), idsOf(byStudent.path("list")));

        JsonNode bySubject = adminList(teacherA.getId(), "{\"subjectId\":" + math.getId() + "}");
        assertEquals(1, bySubject.path("total").asInt());
        assertEquals(List.of(old2.getId()), idsOf(bySubject.path("list")));

        JsonNode byKeyword = adminList(teacherA.getId(), "{\"keyword\":\"李\"}");
        assertEquals(1, byKeyword.path("total").asInt());
        assertEquals(List.of(old2.getId()), idsOf(byKeyword.path("list")));

        JsonNode noMatch = adminList(teacherA.getId(),
                "{\"studentId\":" + zhang.student().getId() + ",\"subjectId\":" + math.getId() + "}");
        assertEquals(0, noMatch.path("total").asInt());
        assertTrue(noMatch.path("list").isEmpty());
    }

    @Test
    void legacyListRejectsKeywordLongerThan20Chars() throws Exception {
        String longKeyword = "张".repeat(21);
        assertCode(40001, postReq(teacherA.getId(), SOURCE_ADMIN,
                "/api/lessons/legacy-pending", "{\"keyword\":\"" + longKeyword + "\"}"));
    }

    @Test
    void backfillCompletedWritesNoteAttachmentAndAdminAudit() throws Exception {
        YearMonth current = YearMonth.from(DateTimeUtil.today());
        Enrolled zhang = enroll(teacherA, "张三", chinese, 20000);
        Lesson lesson = pending(zhang, current.minusMonths(2).atDay(3));
        Attachment attachment = createAttachment(teacherA.getId(), "/uploads/2026/12/legacy.png");

        String body = "{\"targetStatus\":\"COMPLETED\",\"remark\":\"历史补录完成\",\"attachmentIds\":["
                + attachment.getId() + "],\"note\":{\"content\":\"补录内容\",\"homework\":\"练习\",\"feedback\":\"不错\"}}";
        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN,
                "/api/lessons/" + lesson.getId() + "/backfill", body));

        assertTrue(action.path("deferredLessonId").isNull());
        assertTrue(action.path("cancelledDeferredLessonId").isNull());
        assertEquals("COMPLETED", action.path("lesson").path("status").asText());
        assertEquals(120, action.path("lesson").path("actualMinutes").asInt());
        assertTrue(action.path("lesson").path("hasNote").asBoolean());
        assertEquals("补录内容", action.path("lesson").path("note").path("content").asText());

        Lesson db = reload(lesson.getId());
        assertEquals("COMPLETED", db.getStatus());
        assertEquals(120, db.getActualMinutes());
        assertEquals(0, db.getShortMinutes());
        assertNull(db.getDeductionState());

        OperationLog log = singleLog(lesson.getId(), "LESSON_COMPLETE");
        assertEquals("PENDING", log.getFromStatus());
        assertEquals("COMPLETED", log.getToStatus());
        assertEquals("历史补录完成", log.getRemark());
        assertEquals(SOURCE_ADMIN, log.getSourceClient());
        assertEquals(zhang.student().getId(), log.getStudentId());
        assertEquals(teacherA.getId(), log.getActorId());
        assertEquals(log.getId(), attachmentMapper.selectById(attachment.getId()).getLogId());
    }

    @Test
    void backfillPartialReusesDeductionFlowAndRequiresActualMinutes() throws Exception {
        YearMonth current = YearMonth.from(DateTimeUtil.today());
        Enrolled zhang = enroll(teacherA, "张三", chinese, 20000);
        Lesson lesson = pending(zhang, current.minusMonths(2).atDay(3));

        Lesson missingActual = pending(zhang, current.minusMonths(2).atDay(4));
        assertCode(40001, postReq(teacherA.getId(), SOURCE_ADMIN,
                "/api/lessons/" + missingActual.getId() + "/backfill",
                "{\"targetStatus\":\"PARTIAL\",\"remark\":\"缺少实上时长\"}"));
        assertEquals("PENDING", reload(missingActual.getId()).getStatus());
        assertEquals(0, logsOf(missingActual.getId()).size());

        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN,
                "/api/lessons/" + lesson.getId() + "/backfill",
                "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":30,\"remark\":\"历史补录部分上课\"}"));

        assertEquals("PARTIAL", action.path("lesson").path("status").asText());
        assertEquals(30, action.path("lesson").path("actualMinutes").asInt());
        assertEquals(90, action.path("lesson").path("shortMinutes").asInt());
        assertEquals(15000, action.path("lesson").path("deductionAmount").asInt());
        assertEquals("PENDING", action.path("lesson").path("deductionState").asText());

        Lesson db = reload(lesson.getId());
        assertEquals("PARTIAL", db.getStatus());
        assertEquals(15000, db.getDeductionAmount());

        OperationLog log = singleLog(lesson.getId(), "LESSON_PARTIAL");
        assertEquals("PENDING", log.getFromStatus());
        assertEquals("PARTIAL", log.getToStatus());
        assertEquals("历史补录部分上课", log.getRemark());
        assertEquals(SOURCE_ADMIN, log.getSourceClient());
        JsonNode extra = objectMapper.readTree(log.getExtra());
        assertEquals(30, extra.path("actualMinutes").asInt());
        assertEquals(90, extra.path("shortMinutes").asInt());
        assertEquals(15000, extra.path("deductionAmount").asInt());
    }

    @Test
    void backfillLeaveCreatesDeferredAndKeepsHistoricalBillUnchanged() throws Exception {
        YearMonth current = YearMonth.from(DateTimeUtil.today());
        LocalDate oldDate = current.minusMonths(2).atDay(3);
        String oldMonth = MonthUtil.format(YearMonth.from(oldDate));
        Enrolled zhang = enroll(teacherA, "张三", chinese, 20000);
        Bill bill = createBill(teacherA.getId(), zhang.student().getId(), oldMonth, "UNPAID");
        Integer beforeTotal = billMapper.selectById(bill.getId()).getTotalAmount();

        Lesson lesson = pending(zhang, oldDate);
        lesson.setBillId(bill.getId());
        lessonMapper.updateById(lesson);

        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN,
                "/api/lessons/" + lesson.getId() + "/backfill",
                "{\"targetStatus\":\"LEAVE\",\"remark\":\"历史补录请假\",\"reasonType\":\"ILLNESS\",\"reasonDetail\":\"因病请假\"}"));

        long deferredId = action.path("deferredLessonId").asLong();
        assertTrue(deferredId > 0);
        assertEquals("LEAVE", action.path("lesson").path("status").asText());

        Lesson original = reload(lesson.getId());
        assertEquals("LEAVE", original.getStatus());
        assertEquals(bill.getId(), original.getBillId());

        Lesson deferred = reload(deferredId);
        assertNotNull(deferred);
        assertEquals("DEFERRED_PENDING", deferred.getStatus());
        assertNull(deferred.getLessonDate());
        assertEquals(bill.getId(), deferred.getBillId());
        assertEquals("DEFER", deferred.getOriginType());
        assertEquals(lesson.getId(), deferred.getOriginLessonId());
        assertFalse(deferred.getPausedPending());

        OperationLog leaveLog = singleLog(lesson.getId(), "LESSON_LEAVE");
        assertEquals("PENDING", leaveLog.getFromStatus());
        assertEquals("LEAVE", leaveLog.getToStatus());
        assertEquals("历史补录请假", leaveLog.getRemark());
        assertEquals(SOURCE_ADMIN, leaveLog.getSourceClient());
        OperationLog deferLog = singleLog(deferredId, "LESSON_DEFER_PENDING");
        assertEquals("DEFERRED_PENDING", deferLog.getToStatus());
        assertEquals(SOURCE_ADMIN, deferLog.getSourceClient());

        assertEquals(beforeTotal, billMapper.selectById(bill.getId()).getTotalAmount());
    }

    @Test
    void backfillRejectsNonEligibleOthersAndNonAdminAndDoesNotChangeExistingRules() throws Exception {
        LocalDate today = DateTimeUtil.today();
        YearMonth current = YearMonth.from(today);
        Enrolled zhang = enroll(teacherA, "张三", chinese, 20000);

        Lesson old = pending(zhang, current.minusMonths(2).atDay(3));
        String completedBody = "{\"targetStatus\":\"COMPLETED\",\"remark\":\"历史补录完成\"}";

        // 原有工作台接口仍拒绝早于上月的待上课课次
        assertCode(42202, postReq(teacherA.getId(), SOURCE_WORKBENCH,
                "/api/lessons/" + old.getId() + "/complete", "{}"));
        assertEquals("PENDING", reload(old.getId()).getStatus());
        assertEquals(0, logsOf(old.getId()).size());

        // 补录接口只接受管理后台来源
        assertCode(42201, postReq(teacherA.getId(), SOURCE_WORKBENCH,
                "/api/lessons/" + old.getId() + "/backfill", completedBody));
        assertEquals("PENDING", reload(old.getId()).getStatus());
        assertEquals(0, logsOf(old.getId()).size());

        // 备注说明必填
        assertCode(40001, postReq(teacherA.getId(), SOURCE_ADMIN,
                "/api/lessons/" + old.getId() + "/backfill", "{\"targetStatus\":\"COMPLETED\"}"));
        assertEquals("PENDING", reload(old.getId()).getStatus());
        assertEquals(0, logsOf(old.getId()).size());

        // 上月、暂停待排、已非待上课均不属于历史遗留
        Lesson lastMonth = pending(zhang, current.minusMonths(1).atDay(10));
        assertCode(42202, postReq(teacherA.getId(), SOURCE_ADMIN,
                "/api/lessons/" + lastMonth.getId() + "/backfill", completedBody));

        Lesson paused = pending(zhang, current.minusMonths(2).atDay(5));
        paused.setPausedPending(true);
        lessonMapper.updateById(paused);
        assertCode(42201, postReq(teacherA.getId(), SOURCE_ADMIN,
                "/api/lessons/" + paused.getId() + "/backfill", completedBody));

        Lesson completedOld = newLesson(teacherA.getId(), zhang.student().getId(), zhang.course().getId(),
                current.minusMonths(2).atDay(7), slotA, "COMPLETED");
        assertCode(42201, postReq(teacherA.getId(), SOURCE_ADMIN,
                "/api/lessons/" + completedOld.getId() + "/backfill", completedBody));

        // 其他教师的课次按不存在处理
        Student otherStudent = createStudent("王五");
        Course otherCourse = createCourse(teacherB.getId(), otherStudent.getId(), math.getId());
        Lesson other = newLesson(teacherB.getId(), otherStudent.getId(), otherCourse.getId(),
                current.minusMonths(2).atDay(3), slotB, "PENDING");
        assertCode(40401, postReq(teacherA.getId(), SOURCE_ADMIN,
                "/api/lessons/" + other.getId() + "/backfill", completedBody));
        assertEquals("PENDING", reload(other.getId()).getStatus());

        // 成功补录后再次提交应被拒绝，且不重复写操作记录
        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN,
                "/api/lessons/" + old.getId() + "/backfill", completedBody));
        assertEquals("COMPLETED", action.path("lesson").path("status").asText());
        assertCode(42201, postReq(teacherA.getId(), SOURCE_ADMIN,
                "/api/lessons/" + old.getId() + "/backfill", completedBody));
        assertEquals(1, logsOf(old.getId()).size());
    }
}
