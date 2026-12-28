package com.css.lesson;

import com.css.auth.entity.Teacher;
import com.css.billing.entity.Bill;
import com.css.common.log.entity.OperationLog;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.lesson.entity.LessonNote;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 后台纠错集成测试（tasks 5.3 / api-contract.md §7.4 / backend-design §4.4）：
 * 6 条合法纠错、PENDING 直跳 42207、折价已入账/已转未挂账 42208、顺延已补/已撤销 42209、无日期范围限制、课后记录覆盖规则。
 */
class LessonCorrectionApiTest extends LessonTestSupport {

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

    private Lesson lesson(Enrolled e, LocalDate date, String status) {
        return newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), date, slot, status);
    }

    private String correctPath(Lesson lesson) {
        return "/api/lessons/" + lesson.getId() + "/correct";
    }

    // ================================================================== 合法纠错

    @Test
    void correctCompletedToLeaveCreatesDeferredAndLogs() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        LocalDate today = DateTimeUtil.today();
        String month = MonthUtil.format(YearMonth.from(today));
        Bill bill = createBill(teacherA.getId(), e.student().getId(), month, "UNPAID");
        Lesson lesson = lesson(e, today, "COMPLETED");
        lesson.setActualMinutes(120);
        lesson.setBillId(bill.getId());
        lessonMapper.updateById(lesson);

        assertEquals(1, countLiveLessons(e.student().getId()));

        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN, correctPath(lesson),
                "{\"targetStatus\":\"LEAVE\",\"reasonType\":\"ILLNESS\",\"reasonDetail\":\"临时发烧\",\"remark\":\"改判请假\"}"));
        long deferredId = action.path("deferredLessonId").asLong();
        assertTrue(deferredId > 0);
        assertTrue(action.path("cancelledDeferredLessonId").isNull());
        assertEquals("LEAVE", action.path("lesson").path("status").asText());
        assertEquals("请假", action.path("lesson").path("statusLabel").asText());
        assertTrue(action.path("lesson").path("actualMinutes").isNull());
        assertEquals(0, action.path("lesson").path("shortMinutes").asInt());

        Lesson original = reload(lesson.getId());
        assertEquals("LEAVE", original.getStatus());
        assertNull(original.getActualMinutes());
        assertEquals(0, original.getShortMinutes());
        assertNull(original.getDeductionState());

        Lesson deferred = reload(deferredId);
        assertNotNull(deferred);
        assertEquals("DEFERRED_PENDING", deferred.getStatus());
        assertNull(deferred.getLessonDate());
        assertEquals("DEFER", deferred.getOriginType());
        assertEquals(lesson.getId(), deferred.getOriginLessonId());
        assertEquals(bill.getId(), deferred.getBillId());
        assertEquals(original.getBelongMonth(), deferred.getBelongMonth());
        assertEquals("晚辅", deferred.getSlotName());
        assertEquals(120, deferred.getPlannedMinutes());
        assertNull(deferred.getDeductionState());

        OperationLog leaveLog = singleLog(lesson.getId(), "LESSON_CORRECT_TO_LEAVE");
        assertEquals("COMPLETED", leaveLog.getFromStatus());
        assertEquals("LEAVE", leaveLog.getToStatus());
        assertEquals("改判请假", leaveLog.getRemark());
        assertEquals("web-admin", leaveLog.getSourceClient());

        OperationLog deferLog = singleLog(deferredId, "LESSON_DEFER_PENDING");
        assertNull(deferLog.getFromStatus());
        assertEquals("DEFERRED_PENDING", deferLog.getToStatus());
        assertEquals("由课次 " + lesson.getId() + " 请假生成", deferLog.getRemark());

        // 活记录唯一：原 COMPLETED 转 LEAVE 死记录，新增 1 条 DEFERRED_PENDING 活记录
        assertEquals(1, countLiveLessons(e.student().getId()));
    }

    @Test
    void correctPartialToLeaveClearsPendingDeduction() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        Lesson lesson = lesson(e, DateTimeUtil.today(), "PARTIAL");
        lesson.setActualMinutes(30);
        lesson.setShortMinutes(90);
        lesson.setDeductionState("PENDING");
        lesson.setDeductionAmount(15000);
        lessonMapper.updateById(lesson);

        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN, correctPath(lesson),
                "{\"targetStatus\":\"LEAVE\",\"reasonType\":\"FAMILY\",\"reasonDetail\":\"家中有事\",\"remark\":\"没上成\"}"));
        long deferredId = action.path("deferredLessonId").asLong();
        assertTrue(deferredId > 0);
        assertEquals("LEAVE", action.path("lesson").path("status").asText());
        assertTrue(action.path("lesson").path("deductionState").isNull());
        assertTrue(action.path("lesson").path("deductionStateLabel").isNull());
        assertEquals(0, action.path("lesson").path("deductionAmount").asInt());
        assertTrue(action.path("lesson").path("actualMinutes").isNull());
        assertEquals(0, action.path("lesson").path("shortMinutes").asInt());

        Lesson original = reload(lesson.getId());
        assertEquals("LEAVE", original.getStatus());
        assertNull(original.getDeductionState());
        assertEquals(0, original.getDeductionAmount());
        assertEquals(0, original.getShortMinutes());
        assertNull(original.getActualMinutes());

        assertEquals("DEFERRED_PENDING", reload(deferredId).getStatus());
        OperationLog log = singleLog(lesson.getId(), "LESSON_CORRECT_TO_LEAVE");
        assertEquals("PARTIAL", log.getFromStatus());
        assertEquals("LEAVE", log.getToStatus());
    }

    @Test
    void correctPartialWithNullDeductionStateToLeaveIsAllowed() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        Lesson lesson = lesson(e, DateTimeUtil.today(), "PARTIAL");
        lesson.setActualMinutes(30);
        lesson.setShortMinutes(90);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        lessonMapper.updateById(lesson);

        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN, correctPath(lesson),
                "{\"targetStatus\":\"LEAVE\",\"reasonType\":\"WEATHER\",\"reasonDetail\":\"暴雨无法到校\"}"));
        assertTrue(action.path("deferredLessonId").asLong() > 0);
        assertEquals("LEAVE", reload(lesson.getId()).getStatus());
        assertEquals("PARTIAL", singleLog(lesson.getId(), "LESSON_CORRECT_TO_LEAVE").getFromStatus());
    }

    @Test
    void correctLeaveToCompletedCancelsDeferredChild() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        Lesson lesson = lesson(e, DateTimeUtil.today(), "PENDING");

        JsonNode leaveAction = dataOf(postReq(teacherA.getId(), "/api/lessons/" + lesson.getId() + "/leave",
                "{\"reasonType\":\"ILLNESS\",\"reasonDetail\":\"身体不适\",\"remark\":\"先请假\"}"));
        long childId = leaveAction.path("deferredLessonId").asLong();
        assertEquals("LEAVE", reload(lesson.getId()).getStatus());
        assertEquals(1, countLiveLessons(e.student().getId()));

        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN, correctPath(lesson),
                "{\"targetStatus\":\"COMPLETED\",\"remark\":\"其实上了\"}"));
        assertTrue(action.path("deferredLessonId").isNull());
        assertEquals(childId, action.path("cancelledDeferredLessonId").asLong());
        assertEquals("COMPLETED", action.path("lesson").path("status").asText());
        assertEquals(120, action.path("lesson").path("actualMinutes").asInt());
        assertEquals(0, action.path("lesson").path("shortMinutes").asInt());
        assertTrue(action.path("lesson").path("deductionState").isNull());

        Lesson original = reload(lesson.getId());
        assertEquals("COMPLETED", original.getStatus());
        assertEquals(120, original.getActualMinutes());
        assertEquals(0, original.getShortMinutes());

        Lesson child = reload(childId);
        assertEquals("CANCELLED", child.getStatus());
        assertEquals("纠错撤销顺延待排", child.getRemark());

        OperationLog cancelLog = singleLog(childId, "LESSON_CORRECT_CANCEL_DEFER");
        assertEquals("DEFERRED_PENDING", cancelLog.getFromStatus());
        assertEquals("CANCELLED", cancelLog.getToStatus());
        assertEquals("原课次 " + lesson.getId() + " 纠错回已完成，撤销顺延待排", cancelLog.getRemark());
        assertEquals("web-admin", cancelLog.getSourceClient());

        OperationLog completedLog = singleLog(lesson.getId(), "LESSON_CORRECT_TO_COMPLETED");
        assertEquals("LEAVE", completedLog.getFromStatus());
        assertEquals("COMPLETED", completedLog.getToStatus());
        assertEquals("其实上了", completedLog.getRemark());

        // 活记录唯一：原课次复活为 COMPLETED，子记录 CANCELLED 为死记录
        assertEquals(1, countLiveLessons(e.student().getId()));
    }

    @Test
    void correctLeaveToPartialRecomputesDeductionAndCancelsDeferred() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        Lesson lesson = lesson(e, DateTimeUtil.today(), "PENDING");
        long childId = dataOf(postReq(teacherA.getId(), "/api/lessons/" + lesson.getId() + "/leave",
                        "{\"reasonType\":\"OTHER\",\"reasonDetail\":\"临时有安排\"}"))
                .path("deferredLessonId").asLong();

        // 实上时长缺失/越界 → 40001，且不改变任何状态
        assertCode(40001, postReq(teacherA.getId(), correctPath(lesson), "{\"targetStatus\":\"PARTIAL\"}"));
        assertCode(40001, postReq(teacherA.getId(), correctPath(lesson), "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":120}"));
        assertCode(40001, postReq(teacherA.getId(), correctPath(lesson), "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":0}"));
        assertEquals("LEAVE", reload(lesson.getId()).getStatus());
        assertEquals("DEFERRED_PENDING", reload(childId).getStatus());
        assertEquals(0, logsOfAction(lesson.getId(), "LESSON_CORRECT_TO_PARTIAL").size());

        // 合法：计划 120、实上 30、单价 200 元 → 少上 90 分钟、折价 15000 分
        JsonNode action = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN, correctPath(lesson),
                "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":30,\"remark\":\"改判部分\"}"));
        assertTrue(action.path("deferredLessonId").isNull());
        assertEquals(childId, action.path("cancelledDeferredLessonId").asLong());
        assertEquals("PARTIAL", action.path("lesson").path("status").asText());
        assertEquals(30, action.path("lesson").path("actualMinutes").asInt());
        assertEquals(90, action.path("lesson").path("shortMinutes").asInt());
        assertEquals(15000, action.path("lesson").path("deductionAmount").asInt());
        assertEquals("PENDING", action.path("lesson").path("deductionState").asText());

        Lesson original = reload(lesson.getId());
        assertEquals("PARTIAL", original.getStatus());
        assertEquals(30, original.getActualMinutes());
        assertEquals(90, original.getShortMinutes());
        assertEquals(15000, original.getDeductionAmount());
        assertEquals("PENDING", original.getDeductionState());

        Lesson child = reload(childId);
        assertEquals("CANCELLED", child.getStatus());
        assertEquals("纠错撤销顺延待排", child.getRemark());

        assertEquals("DEFERRED_PENDING", singleLog(childId, "LESSON_CORRECT_CANCEL_DEFER").getFromStatus());
        OperationLog partialLog = singleLog(lesson.getId(), "LESSON_CORRECT_TO_PARTIAL");
        assertEquals("LEAVE", partialLog.getFromStatus());
        assertEquals("PARTIAL", partialLog.getToStatus());
        assertEquals("改判部分", partialLog.getRemark());
        JsonNode extra = objectMapper.readTree(partialLog.getExtra());
        assertEquals(30, extra.path("actualMinutes").asInt());
        assertEquals(90, extra.path("shortMinutes").asInt());
        assertEquals(15000, extra.path("deductionAmount").asInt());
    }

    // ================================================================== 42208 / 42209 边界

    @Test
    void correctPartialToLeaveRejectsBilledOrUnbilledRefundDeduction() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        Lesson billed = lesson(e, DateTimeUtil.today(), "PARTIAL");
        billed.setActualMinutes(30);
        billed.setShortMinutes(90);
        billed.setDeductionState("BILLED");
        billed.setDeductionAmount(15000);
        lessonMapper.updateById(billed);

        assertCode(42208, postReq(teacherA.getId(), correctPath(billed), "{\"targetStatus\":\"LEAVE\"}"));
        Lesson afterBilled = reload(billed.getId());
        assertEquals("PARTIAL", afterBilled.getStatus());
        assertEquals("BILLED", afterBilled.getDeductionState());
        assertEquals(15000, afterBilled.getDeductionAmount());
        assertEquals(90, afterBilled.getShortMinutes());
        assertEquals(30, afterBilled.getActualMinutes());
        assertEquals(0, logsOf(billed.getId()).size());
        assertEquals(0, countDeferredChildren(billed.getId()));

        Lesson unbilledRefund = lesson(e, DateTimeUtil.today(), "PARTIAL");
        unbilledRefund.setActualMinutes(30);
        unbilledRefund.setShortMinutes(90);
        unbilledRefund.setDeductionState("UNBILLED_REFUND");
        unbilledRefund.setDeductionAmount(15000);
        lessonMapper.updateById(unbilledRefund);

        assertCode(42208, postReq(teacherA.getId(), correctPath(unbilledRefund), "{\"targetStatus\":\"LEAVE\"}"));
        assertEquals("PARTIAL", reload(unbilledRefund.getId()).getStatus());
        assertEquals("UNBILLED_REFUND", reload(unbilledRefund.getId()).getDeductionState());
        assertEquals(0, logsOf(unbilledRefund.getId()).size());
        assertEquals(0, countDeferredChildren(unbilledRefund.getId()));
    }

    @Test
    void correctLeaveToCompletedRejectsHandledOrMissingDeferredChild() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        LocalDate today = DateTimeUtil.today();
        String month = MonthUtil.format(YearMonth.from(today));

        // 无子记录 → 42209
        Lesson noChild = lesson(e, today, "LEAVE");
        assertCode(42209, postReq(teacherA.getId(), correctPath(noChild), "{\"targetStatus\":\"COMPLETED\"}"));
        assertCode(42209, postReq(teacherA.getId(), correctPath(noChild), "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":30}"));
        assertEquals("LEAVE", reload(noChild.getId()).getStatus());
        assertEquals(0, logsOf(noChild.getId()).size());

        // 子记录已补（DEFERRED_SCHEDULED）→ 42209
        Lesson scheduled = lesson(e, today, "LEAVE");
        insertDeferredChild(scheduled, "DEFERRED_SCHEDULED");
        assertCode(42209, postReq(teacherA.getId(), correctPath(scheduled), "{\"targetStatus\":\"COMPLETED\"}"));
        assertEquals("LEAVE", reload(scheduled.getId()).getStatus());
        assertEquals(0, logsOf(scheduled.getId()).size());

        // 子记录已撤销（CANCELLED）→ 42209
        Lesson cancelledChild = lesson(e, today, "LEAVE");
        insertDeferredChild(cancelledChild, "CANCELLED");
        assertCode(42209, postReq(teacherA.getId(), correctPath(cancelledChild), "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":30}"));
        assertEquals("LEAVE", reload(cancelledChild.getId()).getStatus());
        assertEquals(0, logsOf(cancelledChild.getId()).size());

        // 子记录为其它来源类型（非 DEFER，如 MAKEUP）不视为该请假的顺延待排 → 42209
        Lesson otherOrigin = lesson(e, today, "LEAVE");
        Lesson unrelated = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), null, slot,
                "DEFERRED_PENDING", month);
        unrelated.setOriginType("MAKEUP");
        unrelated.setOriginLessonId(otherOrigin.getId());
        lessonMapper.updateById(unrelated);
        assertCode(42209, postReq(teacherA.getId(), correctPath(otherOrigin), "{\"targetStatus\":\"COMPLETED\"}"));
        assertEquals("LEAVE", reload(otherOrigin.getId()).getStatus());
        assertEquals("DEFERRED_PENDING", reload(unrelated.getId()).getStatus());
    }

    // ================================================================== 非法流转 42207

    @Test
    void correctRejectsIllegalTransitions() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        LocalDate today = DateTimeUtil.today();
        YearMonth current = YearMonth.from(today);
        String month = MonthUtil.format(current);

        Lesson pending = lesson(e, today, "PENDING");
        assertCode(42207, postReq(teacherA.getId(), correctPath(pending), "{\"targetStatus\":\"COMPLETED\"}"));
        assertCode(42207, postReq(teacherA.getId(), correctPath(pending), "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":30}"));
        assertCode(42207, postReq(teacherA.getId(), correctPath(pending), "{\"targetStatus\":\"LEAVE\"}"));
        assertEquals("PENDING", reload(pending.getId()).getStatus());
        assertEquals(0, logsOf(pending.getId()).size());

        Lesson completed = lesson(e, today, "COMPLETED");
        assertCode(42207, postReq(teacherA.getId(), correctPath(completed), "{\"targetStatus\":\"COMPLETED\"}"));
        assertCode(42207, postReq(teacherA.getId(), correctPath(completed), "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":30}"));
        assertEquals("COMPLETED", reload(completed.getId()).getStatus());
        assertEquals(0, logsOf(completed.getId()).size());

        Lesson partial = lesson(e, today, "PARTIAL");
        partial.setActualMinutes(60);
        partial.setShortMinutes(60);
        partial.setDeductionState("PENDING");
        partial.setDeductionAmount(10000);
        lessonMapper.updateById(partial);
        assertCode(42207, postReq(teacherA.getId(), correctPath(partial), "{\"targetStatus\":\"COMPLETED\"}"));
        assertCode(42207, postReq(teacherA.getId(), correctPath(partial), "{\"targetStatus\":\"PARTIAL\",\"actualMinutes\":30}"));
        assertEquals("PARTIAL", reload(partial.getId()).getStatus());
        assertEquals(0, logsOf(partial.getId()).size());

        Lesson leave = lesson(e, today, "LEAVE");
        assertCode(42207, postReq(teacherA.getId(), correctPath(leave), "{\"targetStatus\":\"LEAVE\"}"));
        assertEquals("LEAVE", reload(leave.getId()).getStatus());

        Lesson deferred = newLesson(teacherA.getId(), e.student().getId(), e.course().getId(), null, slot,
                "DEFERRED_PENDING", month);
        assertCode(42207, postReq(teacherA.getId(), correctPath(deferred), "{\"targetStatus\":\"COMPLETED\"}"));
        assertCode(42207, postReq(teacherA.getId(), correctPath(deferred), "{\"targetStatus\":\"LEAVE\"}"));

        Lesson rescheduled = lesson(e, today, "RESCHEDULED");
        assertCode(42207, postReq(teacherA.getId(), correctPath(rescheduled), "{\"targetStatus\":\"LEAVE\"}"));

        Lesson cancelled = lesson(e, today, "CANCELLED");
        assertCode(42207, postReq(teacherA.getId(), correctPath(cancelled), "{\"targetStatus\":\"LEAVE\"}"));

        Lesson deferredScheduled = lesson(e, today, "DEFERRED_SCHEDULED");
        assertCode(42207, postReq(teacherA.getId(), correctPath(deferredScheduled), "{\"targetStatus\":\"LEAVE\"}"));

        // 未知目标状态 / 缺失 targetStatus → 42207 / 40001
        assertCode(42207, postReq(teacherA.getId(), correctPath(completed), "{\"targetStatus\":\"PENDING\"}"));
        assertCode(42207, postReq(teacherA.getId(), correctPath(completed), "{\"targetStatus\":\"DEFERRED_PENDING\"}"));
        assertCode(40001, postReq(teacherA.getId(), correctPath(completed), "{}"));
        assertCode(40001, postReq(teacherA.getId(), correctPath(completed), "{\"targetStatus\":\"  \"}"));
        assertCode(40001, postReq(teacherA.getId(), correctPath(completed), null));
        assertEquals("COMPLETED", reload(completed.getId()).getStatus());

        // 跨教师 / 不存在 → 40401
        assertCode(40401, postReq(teacherB.getId(), correctPath(completed), "{\"targetStatus\":\"LEAVE\"}"));
        assertCode(40401, postReq(teacherA.getId(), "/api/lessons/99999999/correct", "{\"targetStatus\":\"LEAVE\"}"));
        assertEquals("COMPLETED", reload(completed.getId()).getStatus());
    }

    @Test
    void correctHasNoDateRangeLimit() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        YearMonth current = YearMonth.from(DateTimeUtil.today());
        LocalDate oldDate = current.minusMonths(6).atDay(10);
        Lesson old = lesson(e, oldDate, "COMPLETED");
        old.setActualMinutes(120);
        lessonMapper.updateById(old);

        // 6 个月前的已完成课次可直接改判请假（无日期范围限制）
        JsonNode toLeave = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN, correctPath(old),
                "{\"targetStatus\":\"LEAVE\",\"reasonType\":\"FAMILY\",\"reasonDetail\":\"家庭活动\"}"));
        long childId = toLeave.path("deferredLessonId").asLong();
        assertTrue(childId > 0);
        assertEquals("LEAVE", reload(old.getId()).getStatus());
        assertEquals(MonthUtil.format(current.minusMonths(6)), reload(old.getId()).getBelongMonth());
        assertEquals(reload(old.getId()).getBelongMonth(), reload(childId).getBelongMonth(), "顺延待排继承来源月");

        // 再改判回已完成（同样不受日期范围限制）
        JsonNode toCompleted = dataOf(postReq(teacherA.getId(), SOURCE_ADMIN, correctPath(old), "{\"targetStatus\":\"COMPLETED\"}"));
        assertEquals(childId, toCompleted.path("cancelledDeferredLessonId").asLong());
        assertEquals("COMPLETED", reload(old.getId()).getStatus());
        assertEquals(120, reload(old.getId()).getActualMinutes());
        assertEquals("CANCELLED", reload(childId).getStatus());
    }

    // ================================================================== 纠错携带课后记录

    @Test
    void correctNoteKeepsExistingNonBlankFieldsAndCreatesWhenAbsent() throws Exception {
        Enrolled e = enroll(teacherA, "张三", 20000);
        LocalDate today = DateTimeUtil.today();

        // 已有记录：改判请假时仅用非空字段覆盖
        Lesson withNote = lesson(e, today, "COMPLETED");
        createNoteRow(withNote.getId(), "旧内容", "旧作业", "旧反馈");
        JsonNode toLeave = dataOf(postReq(teacherA.getId(), correctPath(withNote),
                "{\"targetStatus\":\"LEAVE\",\"reasonType\":\"ILLNESS\",\"reasonDetail\":\"不舒服\",\"note\":{\"content\":\"新内容\"}}"));
        long childId = toLeave.path("deferredLessonId").asLong();
        assertEquals("新内容", toLeave.path("lesson").path("note").path("content").asText());
        assertEquals("旧作业", toLeave.path("lesson").path("note").path("homework").asText());
        assertEquals("旧反馈", toLeave.path("lesson").path("note").path("feedback").asText());

        // 改判回已完成：继续保留未覆盖字段
        JsonNode back = dataOf(postReq(teacherA.getId(), correctPath(withNote),
                "{\"targetStatus\":\"COMPLETED\",\"note\":{\"homework\":\"新作业\",\"feedback\":\"新反馈\"}}"));
        assertEquals(childId, back.path("cancelledDeferredLessonId").asLong());
        assertEquals("新内容", back.path("lesson").path("note").path("content").asText());
        assertEquals("新作业", back.path("lesson").path("note").path("homework").asText());
        assertEquals("新反馈", back.path("lesson").path("note").path("feedback").asText());
        LessonNote stored = lessonNoteMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<LessonNote>()
                        .eq(LessonNote::getLessonId, withNote.getId()));
        assertEquals("新内容", stored.getContent());
        assertEquals("新作业", stored.getHomework());
        assertEquals("新反馈", stored.getFeedback());

        // 无记录时非全空则创建；全空/不传不创建
        Lesson withoutNote = lesson(e, today, "COMPLETED");
        assertOk(postReq(teacherA.getId(), correctPath(withoutNote),
                "{\"targetStatus\":\"LEAVE\",\"reasonType\":\"OTHER\",\"reasonDetail\":\"临时调整\"}"));
        Lesson noNoteLeave = lesson(e, today, "LEAVE");
        insertDeferredChild(noNoteLeave, "DEFERRED_PENDING");
        JsonNode created = dataOf(postReq(teacherA.getId(), correctPath(noNoteLeave),
                "{\"targetStatus\":\"COMPLETED\",\"note\":{\"content\":\"补记内容\"}}"));
        assertEquals("补记内容", created.path("lesson").path("note").path("content").asText());
        assertEquals("", created.path("lesson").path("note").path("homework").asText());
        assertEquals("", created.path("lesson").path("note").path("feedback").asText());
        assertTrue(created.path("lesson").path("hasNote").asBoolean());
    }

    private long countDeferredChildren(long originLessonId) {
        return lessonMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getOriginLessonId, originLessonId)
                .eq(Lesson::getOriginType, "DEFER"));
    }
}
