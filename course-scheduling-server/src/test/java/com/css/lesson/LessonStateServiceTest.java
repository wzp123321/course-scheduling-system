package com.css.lesson;

import com.css.auth.entity.Teacher;
import com.css.billing.entity.Bill;
import com.css.common.enums.SourceClient;
import com.css.common.log.dto.OpMeta;
import com.css.common.log.entity.OperationLog;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.lesson.service.LessonStateService;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LessonStateService 直接调用测试（tasks 5.2 / backend-design §3.5.2 流转表 1–14）：
 * 排课新增、暂停标记与恢复、取消排课、顺延、调课、顺延补课、退课作废、折价单价解析与四舍五入。
 */
class LessonStateServiceTest extends LessonTestSupport {

    @Autowired
    private LessonStateService lessonStateService;

    private Teacher teacher;
    private Subject chinese;
    private Slot slot;
    private Student student;
    private Course course;

    @BeforeEach
    void setUp() {
        teacher = createTeacher("王老师");
        chinese = chineseSubject();
        slot = createSlot(teacher.getId(), "晚辅");
        student = createStudent("张三");
        course = createCourse(teacher.getId(), student.getId(), chinese.getId());
        createPrice(student.getId(), chinese.getId(), 20000);
    }

    private Lesson pending(LocalDate date) {
        return newLesson(teacher.getId(), student.getId(), course.getId(), date, slot, "PENDING");
    }

    // ------------------------------------------------------------------ 流转 1

    @Test
    void createOnScheduleInitialisesPendingLessonAndWritesLog() throws Exception {
        LocalDate today = DateTimeUtil.today();
        Lesson created = lessonStateService.createOnSchedule(teacher.getId(), course, today, slot,
                SourceClient.WEB_ADMIN, "排课新增");

        assertNotNull(created.getId());
        Lesson db = reload(created.getId());
        assertEquals(teacher.getId(), db.getTeacherId());
        assertEquals(student.getId(), db.getStudentId());
        assertEquals(course.getId(), db.getCourseId());
        assertEquals(today, db.getLessonDate());
        assertEquals(slot.getId(), db.getSlotId());
        assertEquals("晚辅", db.getSlotName());
        assertEquals(slot.getStartTime(), db.getSlotStart());
        assertEquals(slot.getEndTime(), db.getSlotEnd());
        assertEquals(120, db.getPlannedMinutes());
        assertNull(db.getActualMinutes());
        assertEquals(0, db.getShortMinutes());
        assertEquals("PENDING", db.getStatus());
        assertNull(db.getBillId());
        assertEquals("NEW", db.getOriginType());
        assertNull(db.getOriginLessonId());
        assertFalse(db.getPausedPending());
        assertNull(db.getDeductionState());
        assertEquals(0, db.getDeductionAmount());
        assertEquals(MonthUtil.format(YearMonth.from(today)), db.getBelongMonth());
        assertEquals("排课新增", db.getRemark());

        OperationLog log = singleLog(created.getId(), "LESSON_CREATE");
        assertNull(log.getFromStatus());
        assertEquals("PENDING", log.getToStatus());
        assertEquals("排课新增", log.getRemark());
        assertEquals("web-admin", log.getSourceClient());
        assertEquals(student.getId(), log.getStudentId());
    }

    // ------------------------------------------------------------------ 折价单价解析

    @Test
    void resolveDeductionUnitPriceBranches() {
        LocalDate today = DateTimeUtil.today();
        String month = MonthUtil.format(YearMonth.from(today));

        // billId 为空：取该生该学科当前 student_price（20000）
        Lesson unbilled = pending(today);
        assertEquals(20000, lessonStateService.resolveDeductionUnitPrice(unbilled));

        // billId 非空：优先 NORMAL 明细行单价快照
        Bill bill = createBill(teacher.getId(), student.getId(), month, "UNPAID");
        createBillItem(bill.getId(), chinese.getId(), "PRIOR_MONTH", MonthUtil.format(YearMonth.from(today).minusMonths(1)), 19000);
        createBillItem(bill.getId(), chinese.getId(), "NORMAL", month, 21000);
        unbilled.setBillId(bill.getId());
        assertEquals(21000, lessonStateService.resolveDeductionUnitPrice(unbilled));

        // 只有 PRIOR_MONTH 行时取任一行
        Student student2 = createStudent("李四");
        Course course2 = createCourse(teacher.getId(), student2.getId(), chinese.getId());
        createPrice(student2.getId(), chinese.getId(), 30000);
        Bill bill2 = createBill(teacher.getId(), student2.getId(), month, "UNPAID");
        createBillItem(bill2.getId(), chinese.getId(), "PRIOR_MONTH", MonthUtil.format(YearMonth.from(today).minusMonths(1)), 18000);
        Lesson priorOnly = newLesson(teacher.getId(), student2.getId(), course2.getId(), today, slot, "PENDING");
        priorOnly.setBillId(bill2.getId());
        lessonMapper.updateById(priorOnly);
        assertEquals(18000, lessonStateService.resolveDeductionUnitPrice(priorOnly));

        // 已计费但该单无该学科明细 → 42210（不回退当前单价）
        Student student3 = createStudent("王五");
        Course course3 = createCourse(teacher.getId(), student3.getId(), chinese.getId());
        createPrice(student3.getId(), chinese.getId(), 30000);
        Bill bill3 = createBill(teacher.getId(), student3.getId(), month, "UNPAID");
        Lesson noItem = newLesson(teacher.getId(), student3.getId(), course3.getId(), today, slot, "PENDING");
        noItem.setBillId(bill3.getId());
        lessonMapper.updateById(noItem);
        assertEquals(42210, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.resolveDeductionUnitPrice(noItem)).getErrorCode().getCode());

        // 未计费且无 student_price → 42210
        Student student4 = createStudent("赵六");
        Course course4 = createCourse(teacher.getId(), student4.getId(), chinese.getId());
        Lesson noPrice = newLesson(teacher.getId(), student4.getId(), course4.getId(), today, slot, "PENDING");
        assertEquals(42210, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.resolveDeductionUnitPrice(noPrice)).getErrorCode().getCode());
    }

    @Test
    void partialDeductionRoundsHalfUpToCent() {
        LocalDate today = DateTimeUtil.today();

        // 单价 20002 分、计划 120、实上 90 → 少上 30 → 30/120×20002 = 5000.5 → 5001
        Student s1 = createStudent("李四");
        Course c1 = createCourse(teacher.getId(), s1.getId(), chinese.getId());
        createPrice(s1.getId(), chinese.getId(), 20002);
        Lesson l1 = newLesson(teacher.getId(), s1.getId(), c1.getId(), today, slot, "PENDING");
        lessonStateService.partial(l1, SourceClient.WEB_ADMIN, OpMeta.empty(), 90, null);
        assertEquals(5001, reload(l1.getId()).getDeductionAmount());
        assertEquals(30, reload(l1.getId()).getShortMinutes());
        assertEquals("PENDING", reload(l1.getId()).getDeductionState());

        // 计划 3 分钟、实上 1 分钟、单价 100 分 → 少上 2 → 2/3×100 = 66.67 → 67
        Student s2 = createStudent("王五");
        Course c2 = createCourse(teacher.getId(), s2.getId(), chinese.getId());
        createPrice(s2.getId(), chinese.getId(), 100);
        Slot shortSlot = createSlot(teacher.getId(), "短时段", java.time.LocalTime.of(9, 0), java.time.LocalTime.of(9, 3), 2);
        Lesson l2 = newLesson(teacher.getId(), s2.getId(), c2.getId(), today, shortSlot, "PENDING");
        lessonStateService.partial(l2, SourceClient.WEB_ADMIN, OpMeta.empty(), 1, null);
        Lesson db = reload(l2.getId());
        assertEquals(2, db.getShortMinutes());
        assertEquals(67, db.getDeductionAmount());
        assertEquals("PARTIAL", db.getStatus());
        assertEquals(1, db.getActualMinutes());
    }

    // ------------------------------------------------------------------ 流转 12 / 13

    @Test
    void markPausePendingAndResumeToDeferred() throws Exception {
        LocalDate today = DateTimeUtil.today();
        String month = MonthUtil.format(YearMonth.from(today));
        Bill bill = createBill(teacher.getId(), student.getId(), month, "UNPAID");
        Lesson lesson = pending(today);
        lesson.setBillId(bill.getId());
        lesson.setOriginType("RESCHEDULE");
        lesson.setOriginLessonId(777L);
        lessonMapper.updateById(lesson);

        lessonStateService.markPausePending(reload(lesson.getId()), SourceClient.WEB_ADMIN);
        Lesson paused = reload(lesson.getId());
        assertEquals("PENDING", paused.getStatus());
        assertTrue(paused.getPausedPending());
        assertEquals(today, paused.getLessonDate());
        assertEquals(month, paused.getBelongMonth());
        assertEquals(bill.getId(), paused.getBillId());

        OperationLog pauseLog = singleLog(lesson.getId(), "LESSON_PAUSE_PENDING");
        assertEquals("PENDING", pauseLog.getFromStatus());
        assertEquals("PENDING", pauseLog.getToStatus());
        assertEquals("学生暂停，标记暂停待排", pauseLog.getRemark());

        // 已暂停待排再标记 → 42201
        Lesson pausedAgain = reload(lesson.getId());
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.markPausePending(pausedAgain, SourceClient.WEB_ADMIN)).getErrorCode().getCode());

        // 恢复：清标记转 DEFERRED_PENDING，保留 bill_id / belong_month / 快照 / origin
        LessonStateService.DeferredResult result = lessonStateService.resumePausedToDeferred(reload(lesson.getId()), SourceClient.WEB_ADMIN);
        assertEquals(lesson.getId(), result.original().getId());
        assertEquals(lesson.getId(), result.deferred().getId());
        Lesson resumed = reload(lesson.getId());
        assertEquals("DEFERRED_PENDING", resumed.getStatus());
        assertFalse(resumed.getPausedPending());
        assertNull(resumed.getLessonDate());
        assertEquals(month, resumed.getBelongMonth());
        assertEquals(bill.getId(), resumed.getBillId());
        assertEquals("晚辅", resumed.getSlotName());
        assertEquals(120, resumed.getPlannedMinutes());
        assertEquals("RESCHEDULE", resumed.getOriginType());
        assertEquals(777L, resumed.getOriginLessonId());

        OperationLog resumeLog = singleLog(lesson.getId(), "LESSON_PAUSE_RESUME");
        assertEquals("PENDING", resumeLog.getFromStatus());
        assertEquals("DEFERRED_PENDING", resumeLog.getToStatus());
        assertEquals("暂停恢复，转入顺延待排", resumeLog.getRemark());

        // 非暂停待排课次不可恢复
        Lesson normal = pending(today);
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.resumePausedToDeferred(reload(normal.getId()), SourceClient.WEB_ADMIN)).getErrorCode().getCode());
        Lesson completed = newLesson(teacher.getId(), student.getId(), course.getId(), today, slot, "COMPLETED");
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.resumePausedToDeferred(reload(completed.getId()), SourceClient.WEB_ADMIN)).getErrorCode().getCode());
        // 已恢复（DEFERRED_PENDING）不可再恢复
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.resumePausedToDeferred(reload(lesson.getId()), SourceClient.WEB_ADMIN)).getErrorCode().getCode());
    }

    // ------------------------------------------------------------------ 流转 9

    @Test
    void cancelUnbilledCancelsPendingAndRejectsBilledOrNonPending() throws Exception {
        LocalDate today = DateTimeUtil.today();
        Lesson lesson = pending(today);
        Lesson cancelled = lessonStateService.cancelUnbilled(reload(lesson.getId()), SourceClient.WEB_ADMIN,
                new OpMeta("取消排课备注", List.of()));
        assertEquals("CANCELLED", cancelled.getStatus());
        Lesson db = reload(lesson.getId());
        assertEquals("CANCELLED", db.getStatus());
        assertEquals("取消排课", db.getRemark());
        OperationLog log = singleLog(lesson.getId(), "LESSON_CANCEL");
        assertEquals("PENDING", log.getFromStatus());
        assertEquals("CANCELLED", log.getToStatus());
        assertEquals("取消排课备注", log.getRemark());

        // 已计费（bill_id 非空）→ 42204
        Bill bill = createBill(teacher.getId(), student.getId(), MonthUtil.format(YearMonth.from(today)), "UNPAID");
        Lesson billed = pending(today);
        billed.setBillId(bill.getId());
        lessonMapper.updateById(billed);
        assertEquals(42204, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.cancelUnbilled(reload(billed.getId()), SourceClient.WEB_ADMIN, OpMeta.empty())).getErrorCode().getCode());
        assertEquals("PENDING", reload(billed.getId()).getStatus());

        // 非 PENDING / 暂停待排 → 42201
        Lesson completed = newLesson(teacher.getId(), student.getId(), course.getId(), today, slot, "COMPLETED");
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.cancelUnbilled(reload(completed.getId()), SourceClient.WEB_ADMIN, OpMeta.empty())).getErrorCode().getCode());
        Lesson paused = pending(today);
        paused.setPausedPending(true);
        lessonMapper.updateById(paused);
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.cancelUnbilled(reload(paused.getId()), SourceClient.WEB_ADMIN, OpMeta.empty())).getErrorCode().getCode());
    }

    // ------------------------------------------------------------------ 流转 10

    @Test
    void deferCancelsOriginalAndCreatesDeferred() throws Exception {
        LocalDate today = DateTimeUtil.today();
        String month = MonthUtil.format(YearMonth.from(today));
        Bill bill = createBill(teacher.getId(), student.getId(), month, "UNPAID");
        Lesson lesson = pending(today);
        lesson.setBillId(bill.getId());
        lessonMapper.updateById(lesson);

        Lesson deferred = lessonStateService.defer(reload(lesson.getId()), SourceClient.WEB_ADMIN,
                new OpMeta("顺延下月", List.of()));
        assertNotNull(deferred.getId());
        Lesson original = reload(lesson.getId());
        assertEquals("CANCELLED", original.getStatus());
        assertEquals("顺延下月", original.getRemark());

        Lesson d = reload(deferred.getId());
        assertEquals("DEFERRED_PENDING", d.getStatus());
        assertNull(d.getLessonDate());
        assertEquals("DEFER", d.getOriginType());
        assertEquals(lesson.getId(), d.getOriginLessonId());
        assertEquals(bill.getId(), d.getBillId());
        assertEquals(month, d.getBelongMonth());
        assertEquals("晚辅", d.getSlotName());
        assertEquals(120, d.getPlannedMinutes());
        assertEquals("", d.getRemark());

        OperationLog deferLog = singleLog(lesson.getId(), "LESSON_DEFER");
        assertEquals("PENDING", deferLog.getFromStatus());
        assertEquals("CANCELLED", deferLog.getToStatus());
        assertEquals(deferred.getId().longValue(), objectMapper.readTree(deferLog.getExtra()).path("deferredLessonId").asLong());

        OperationLog pendingLog = singleLog(deferred.getId(), "LESSON_DEFER_PENDING");
        assertNull(pendingLog.getFromStatus());
        assertEquals("DEFERRED_PENDING", pendingLog.getToStatus());
        assertEquals("由课次 " + lesson.getId() + " 顺延生成", pendingLog.getRemark());

        // 非 PENDING → 42201
        Lesson completed = newLesson(teacher.getId(), student.getId(), course.getId(), today, slot, "COMPLETED");
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.defer(reload(completed.getId()), SourceClient.WEB_ADMIN, OpMeta.empty())).getErrorCode().getCode());
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.defer(reload(deferred.getId()), SourceClient.WEB_ADMIN, OpMeta.empty())).getErrorCode().getCode());
    }

    // ------------------------------------------------------------------ 流转 8

    @Test
    void rescheduleSameMonthCreatesNewPendingAndMarksOriginal() throws Exception {
        LocalDate today = DateTimeUtil.today();
        YearMonth current = YearMonth.from(today);
        String month = MonthUtil.format(current);
        Slot slotB = createSlot(teacher.getId(), "晚间B", java.time.LocalTime.of(18, 0), java.time.LocalTime.of(19, 30), 2);
        Bill bill = createBill(teacher.getId(), student.getId(), month, "UNPAID");
        Lesson lesson = pending(today);
        lesson.setBillId(bill.getId());
        lessonMapper.updateById(lesson);

        LessonStateService.RescheduleResult result = lessonStateService.reschedule(reload(lesson.getId()), today, slotB,
                SourceClient.WEB_ADMIN, new OpMeta("调课备注", List.of()));
        Lesson original = reload(lesson.getId());
        assertEquals("RESCHEDULED", original.getStatus());
        assertEquals("调至 " + today + " 晚间B 18:00-19:30", original.getRemark());

        Lesson newLesson = reload(result.newLesson().getId());
        assertEquals("PENDING", newLesson.getStatus());
        assertEquals(today, newLesson.getLessonDate());
        assertEquals(slotB.getId(), newLesson.getSlotId());
        assertEquals("晚间B", newLesson.getSlotName());
        assertEquals(slotB.getStartTime(), newLesson.getSlotStart());
        assertEquals(slotB.getEndTime(), newLesson.getSlotEnd());
        assertEquals(90, newLesson.getPlannedMinutes());
        assertNull(newLesson.getActualMinutes());
        assertEquals(0, newLesson.getShortMinutes());
        assertEquals(bill.getId(), newLesson.getBillId());
        assertEquals("RESCHEDULE", newLesson.getOriginType());
        assertEquals(lesson.getId(), newLesson.getOriginLessonId());
        assertFalse(newLesson.getPausedPending());
        assertNull(newLesson.getDeductionState());
        assertEquals(month, newLesson.getBelongMonth());
        assertEquals(course.getId(), newLesson.getCourseId());
        assertEquals(student.getId(), newLesson.getStudentId());
        assertEquals("", newLesson.getRemark());

        OperationLog rescheduleLog = singleLog(lesson.getId(), "LESSON_RESCHEDULE");
        assertEquals("PENDING", rescheduleLog.getFromStatus());
        assertEquals("RESCHEDULED", rescheduleLog.getToStatus());
        assertEquals("调课备注", rescheduleLog.getRemark());
        JsonNode extra = objectMapper.readTree(rescheduleLog.getExtra());
        assertEquals(today.toString(), extra.path("toDate").asText());
        assertEquals(slotB.getId().longValue(), extra.path("toSlotId").asLong());
        assertEquals("晚间B", extra.path("toSlotName").asText());

        OperationLog createLog = singleLog(newLesson.getId(), "LESSON_CREATE");
        assertNull(createLog.getFromStatus());
        assertEquals("PENDING", createLog.getToStatus());
        assertEquals("调课生成，自课次 " + lesson.getId(), createLog.getRemark());

        // 跨月调课 → 42201
        Lesson crossMonth = pending(today);
        LocalDate nextMonth = current.plusMonths(1).atDay(1);
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.reschedule(reload(crossMonth.getId()), nextMonth, slotB, SourceClient.WEB_ADMIN, OpMeta.empty())).getErrorCode().getCode());
        assertEquals("PENDING", reload(crossMonth.getId()).getStatus());

        // 非 PENDING → 42201
        Lesson completed = newLesson(teacher.getId(), student.getId(), course.getId(), today, slot, "COMPLETED");
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.reschedule(reload(completed.getId()), today, slotB, SourceClient.WEB_ADMIN, OpMeta.empty())).getErrorCode().getCode());
    }

    // ------------------------------------------------------------------ 流转 11

    @Test
    void makeupFromDeferredArchivesOriginAndCreatesMakeupPending() throws Exception {
        LocalDate today = DateTimeUtil.today();
        YearMonth current = YearMonth.from(today);
        String month = MonthUtil.format(current);
        Bill bill = createBill(teacher.getId(), student.getId(), month, "UNPAID");
        Lesson deferred = newLesson(teacher.getId(), student.getId(), course.getId(), null, slot,
                "DEFERRED_PENDING", month);
        deferred.setBillId(bill.getId());
        deferred.setOriginType("DEFER");
        deferred.setOriginLessonId(555L);
        lessonMapper.updateById(deferred);

        LessonStateService.MakeupResult result = lessonStateService.makeupFromDeferred(reload(deferred.getId()), today, slot,
                course, SourceClient.WEB_ADMIN, new OpMeta("补课备注", List.of()));
        Lesson origin = reload(deferred.getId());
        assertEquals("DEFERRED_SCHEDULED", origin.getStatus());
        assertEquals("补至 " + today + " 晚辅 19:00-21:00（课次 " + result.newLesson().getId() + "）", origin.getRemark());

        Lesson madeUp = reload(result.newLesson().getId());
        assertEquals("PENDING", madeUp.getStatus());
        assertEquals(today, madeUp.getLessonDate());
        assertEquals(slot.getId(), madeUp.getSlotId());
        assertEquals("晚辅", madeUp.getSlotName());
        assertEquals(120, madeUp.getPlannedMinutes());
        assertEquals(bill.getId(), madeUp.getBillId());
        assertEquals("MAKEUP", madeUp.getOriginType());
        assertEquals(deferred.getId(), madeUp.getOriginLessonId());
        assertEquals(course.getId(), madeUp.getCourseId());
        assertEquals(student.getId(), madeUp.getStudentId());
        assertEquals(teacher.getId(), madeUp.getTeacherId());
        assertFalse(madeUp.getPausedPending());
        assertEquals(month, madeUp.getBelongMonth());
        assertEquals("", madeUp.getRemark());

        OperationLog archiveLog = singleLog(deferred.getId(), "LESSON_MAKEUP_ARCHIVE");
        assertEquals("DEFERRED_PENDING", archiveLog.getFromStatus());
        assertEquals("DEFERRED_SCHEDULED", archiveLog.getToStatus());
        assertEquals("顺延补课：补至 " + today + " 晚辅，新课次 " + madeUp.getId(), archiveLog.getRemark());

        OperationLog applyLog = singleLog(madeUp.getId(), "LESSON_MAKEUP_APPLY");
        assertNull(applyLog.getFromStatus());
        assertEquals("PENDING", applyLog.getToStatus());
        assertEquals("补课备注", applyLog.getRemark());

        // OpMeta 备注为空时用默认备注「顺延补课，自待排课次 {原.id}」
        Lesson deferred2 = newLesson(teacher.getId(), student.getId(), course.getId(), null, slot, "DEFERRED_PENDING", month);
        LessonStateService.MakeupResult result2 = lessonStateService.makeupFromDeferred(reload(deferred2.getId()), today, slot,
                course, SourceClient.WEB_ADMIN, OpMeta.empty());
        assertEquals("顺延补课，自待排课次 " + deferred2.getId(),
                singleLog(result2.newLesson().getId(), "LESSON_MAKEUP_APPLY").getRemark());

        // 原记录非 DEFERRED_PENDING → 42201
        Lesson completed = newLesson(teacher.getId(), student.getId(), course.getId(), today, slot, "COMPLETED");
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.makeupFromDeferred(reload(completed.getId()), today, slot, course, SourceClient.WEB_ADMIN, OpMeta.empty())).getErrorCode().getCode());
        // 已归档的顺延待排不可再次补课 → 42201
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.makeupFromDeferred(reload(deferred.getId()), today, slot, course, SourceClient.WEB_ADMIN, OpMeta.empty())).getErrorCode().getCode());

        // 课程非 ACTIVE / 非该生课程 → 42201
        Lesson deferred3 = newLesson(teacher.getId(), student.getId(), course.getId(), null, slot, "DEFERRED_PENDING", month);
        Course closed = new Course();
        closed.setTeacherId(teacher.getId());
        closed.setStudentId(student.getId());
        closed.setSubjectId(chinese.getId());
        closed.setStatus("CLOSED");
        closed.setRound(2);
        courseMapper.insert(closed);
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.makeupFromDeferred(reload(deferred3.getId()), today, slot, closed, SourceClient.WEB_ADMIN, OpMeta.empty())).getErrorCode().getCode());

        Student otherStudent = createStudent("李四");
        Course otherCourse = createCourse(teacher.getId(), otherStudent.getId(), chinese.getId());
        assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                () -> lessonStateService.makeupFromDeferred(reload(deferred3.getId()), today, slot, otherCourse, SourceClient.WEB_ADMIN, OpMeta.empty())).getErrorCode().getCode());
    }

    // ------------------------------------------------------------------ 流转 14

    @Test
    void voidForWithdrawCancelsLiveRecordsAndRejectsDead() throws Exception {
        LocalDate today = DateTimeUtil.today();
        String month = MonthUtil.format(YearMonth.from(today));

        // PENDING（含暂停待排）→ CANCELLED，暂停标记清 0
        Lesson paused = pending(today);
        paused.setPausedPending(true);
        lessonMapper.updateById(paused);
        lessonStateService.voidForWithdraw(reload(paused.getId()), SourceClient.WEB_ADMIN, "退课作废");
        Lesson dbPaused = reload(paused.getId());
        assertEquals("CANCELLED", dbPaused.getStatus());
        assertFalse(dbPaused.getPausedPending());
        assertEquals("退课作废", dbPaused.getRemark());
        OperationLog log = singleLog(paused.getId(), "LESSON_WITHDRAW_CANCEL");
        assertEquals("PENDING", log.getFromStatus());
        assertEquals("CANCELLED", log.getToStatus());
        assertEquals("退课作废", log.getRemark());

        // COMPLETED → CANCELLED（线下收取提示由调用方拼在 reason 中）
        Lesson completed = newLesson(teacher.getId(), student.getId(), course.getId(), today, slot, "COMPLETED");
        completed.setActualMinutes(120);
        lessonMapper.updateById(completed);
        lessonStateService.voidForWithdraw(reload(completed.getId()), SourceClient.WEB_ADMIN, "退课作废，线下按当前单价收取");
        assertEquals("CANCELLED", reload(completed.getId()).getStatus());
        assertEquals("退课作废，线下按当前单价收取", reload(completed.getId()).getRemark());
        assertEquals("COMPLETED", singleLog(completed.getId(), "LESSON_WITHDRAW_CANCEL").getFromStatus());

        // PARTIAL → CANCELLED
        Lesson partial = newLesson(teacher.getId(), student.getId(), course.getId(), today, slot, "PARTIAL");
        partial.setActualMinutes(30);
        partial.setShortMinutes(90);
        partial.setDeductionState("PENDING");
        partial.setDeductionAmount(15000);
        lessonMapper.updateById(partial);
        lessonStateService.voidForWithdraw(reload(partial.getId()), SourceClient.WEB_ADMIN, "退课作废");
        assertEquals("CANCELLED", reload(partial.getId()).getStatus());
        assertEquals("PARTIAL", singleLog(partial.getId(), "LESSON_WITHDRAW_CANCEL").getFromStatus());

        // DEFERRED_PENDING → CANCELLED
        Lesson deferred = newLesson(teacher.getId(), student.getId(), course.getId(), null, slot, "DEFERRED_PENDING", month);
        lessonStateService.voidForWithdraw(reload(deferred.getId()), SourceClient.WEB_ADMIN, "退课作废");
        assertEquals("CANCELLED", reload(deferred.getId()).getStatus());
        assertEquals("DEFERRED_PENDING", singleLog(deferred.getId(), "LESSON_WITHDRAW_CANCEL").getFromStatus());

        // 死记录 → 42201
        for (String deadStatus : List.of("DEFERRED_SCHEDULED", "RESCHEDULED", "LEAVE", "CANCELLED")) {
            Lesson dead = newLesson(teacher.getId(), student.getId(), course.getId(), today, slot, deadStatus);
            assertEquals(42201, assertThrows(com.css.common.web.BizException.class,
                    () -> lessonStateService.voidForWithdraw(reload(dead.getId()), SourceClient.WEB_ADMIN, "退课作废")).getErrorCode().getCode(),
                    "死记录不可退课作废: " + deadStatus);
            assertEquals(deadStatus, reload(dead.getId()).getStatus());
            assertEquals(0, logsOf(dead.getId()).size());
        }
    }
}
