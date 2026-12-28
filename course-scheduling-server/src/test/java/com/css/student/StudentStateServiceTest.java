package com.css.student;

import com.css.billing.entity.Bill;
import com.css.billing.entity.Refund;
import com.css.common.enums.SourceClient;
import com.css.common.log.entity.OperationLog;
import com.css.lesson.entity.Lesson;
import com.css.student.dto.PriceItemRequest;
import com.css.student.dto.StudentReopenRequest;
import com.css.student.dto.StudentStateRequest;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.service.StudentService;
import com.css.student.service.StudentStateService;
import com.css.common.web.BizException;
import com.css.student.vo.StudentStateResultVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 学生状态机服务直接调用测试（tasks 3.3 / 6.8 回滚一致性）：
 * close / pause / resume / reopen 的合法与非法流转、操作记录、附件绑定，
 * 以及退课结算在异常时不产生半结算（嵌套事务回滚验证）。
 */
@Transactional
class StudentStateServiceTest extends StudentStateTestSupport {

    @Autowired
    private StudentStateService studentStateService;

    @Autowired
    private StudentService studentService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private StudentStateRequest stateRequest(String remark) {
        return new StudentStateRequest(remark, List.of(), "FAMILY", "测试原因");
    }

    private StudentStateRequest stateRequest(String remark, List<Long> attachmentIds) {
        return new StudentStateRequest(remark, attachmentIds, "FAMILY", "测试原因");
    }

    private BizException expectBiz(Runnable action) {
        return assertThrows(BizException.class, action::run);
    }

    private void assertCode(BizException ex, int code) {
        assertEquals(code, ex.getErrorCode().getCode(), "错误码不符: " + ex.getMessage());
    }

    // ------------------------------------------------------------------ close

    @Test
    void closeMovesStudentAndActiveCoursesToClosedAndWritesStudentLog() {
        long chineseId = chineseId();
        long mathId = seedSubject("数学", true, 2).getId();
        Student student = createStudentDirect("张结课", "ACTIVE");
        Course chineseCourse = createCourseDirect(TEACHER_A, student.getId(), chineseId, "ACTIVE", 1);
        Course mathCourse = createCourseDirect(TEACHER_A, student.getId(), mathId, "ACTIVE", 1);
        createPriceDirect(student.getId(), chineseId, 20000);
        createPriceDirect(student.getId(), mathId, 15000);
        Lesson lesson = insertLesson(TEACHER_A, student.getId(), chineseCourse.getId(),
                "PENDING", LocalDate.of(2026, 12, 5), "2026-12");
        var attachment = createAttachment(TEACHER_A, "/uploads/2026/12/close.png");

        StudentStateResultVO result = studentStateService.close(
                TEACHER_A, SourceClient.WEB_ADMIN, student.getId(),
                stateRequest("结课备注", List.of(attachment.getId())));

        assertEquals(student.getId(), result.studentId());
        assertEquals("ACTIVE", result.fromStatus());
        assertEquals("在读", result.fromStatusLabel());
        assertEquals("CLOSED", result.toStatus());
        assertEquals("结课", result.toStatusLabel());
        assertEquals(List.of(chineseCourse.getId(), mathCourse.getId()), result.courseIds());
        assertEquals(0, result.affectedLessonCount());
        assertNull(result.settlement());

        assertEquals("CLOSED", studentMapper.selectById(student.getId()).getStatus());
        assertEquals("CLOSED", courseMapper.selectById(chineseCourse.getId()).getStatus());
        assertEquals("CLOSED", courseMapper.selectById(mathCourse.getId()).getStatus());
        // 不触碰课次、不产生退费
        assertEquals("PENDING", lessonMapper.selectById(lesson.getId()).getStatus());
        assertEquals(0L, refundMapper.selectCount(null));
        assertEquals(0L, billMapper.selectCount(null));
        assertEquals(0L, logsOfObject("LESSON", lesson.getId()).size());

        List<OperationLog> logs = logsOfStudent(student.getId());
        assertEquals(1, logs.size());
        OperationLog log = logs.get(0);
        assertEquals("STUDENT", log.getObjectType());
        assertEquals(student.getId(), log.getObjectId());
        assertEquals("STUDENT_CLOSE", log.getAction());
        assertEquals("ACTIVE", log.getFromStatus());
        assertEquals("CLOSED", log.getToStatus());
        assertEquals("结课备注", log.getRemark());
        assertEquals("web-admin", log.getSourceClient());
        assertEquals(TEACHER_A, log.getTeacherId());
        assertEquals(List.of(attachment.getId()), attachmentIdsOfLog(log.getId()));
    }

    // ------------------------------------------------------------------ pause / resume

    @Test
    void pauseMarksOnlyPendingLessonsPausedAndWritesPerLessonAndStudentLogs() {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "暂停同学", "ACTIVE", chineseId, 20000);
        long studentId = student.getId();
        long courseId = courseOf(studentId, chineseId).getId();
        Lesson pending1 = insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                LocalDate.of(2026, 12, 5), "2026-12");
        Lesson pending2 = insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                LocalDate.of(2026, 12, 6), "2026-12");
        Lesson alreadyPaused = insertLesson(TEACHER_A, studentId, courseId, "PENDING", true,
                LocalDate.of(2026, 12, 7), "2026-12");
        Lesson completed = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                LocalDate.of(2026, 12, 8), "2026-12");
        Lesson deferred = insertLesson(TEACHER_A, studentId, courseId, "DEFERRED_PENDING",
                null, "2026-12");
        Lesson dead = insertLesson(TEACHER_A, studentId, courseId, "CANCELLED",
                LocalDate.of(2026, 12, 10), "2026-12");

        StudentStateResultVO result = studentStateService.pause(
                TEACHER_A, SourceClient.WEB_WORKBENCH, studentId, stateRequest("暂停备注"));

        assertEquals("ACTIVE", result.fromStatus());
        assertEquals("PAUSED", result.toStatus());
        assertEquals("暂停", result.toStatusLabel());
        assertEquals(List.of(courseId), result.courseIds());
        assertEquals(2, result.affectedLessonCount());
        assertNull(result.settlement());

        assertEquals("PAUSED", studentMapper.selectById(studentId).getStatus());
        assertEquals("ACTIVE", courseMapper.selectById(courseId).getStatus());

        for (Lesson lesson : List.of(pending1, pending2)) {
            Lesson saved = lessonMapper.selectById(lesson.getId());
            assertEquals("PENDING", saved.getStatus());
            assertTrue(saved.getPausedPending());
            assertEquals(lesson.getLessonDate(), saved.getLessonDate());
            assertEquals(lesson.getBelongMonth(), saved.getBelongMonth());
            assertEquals(1, logsOfObjectAction("LESSON", lesson.getId(), "LESSON_PAUSE_PENDING").size());
            OperationLog lessonLog = logsOfObject("LESSON", lesson.getId()).get(0);
            assertEquals("PENDING", lessonLog.getFromStatus());
            assertEquals("PENDING", lessonLog.getToStatus());
            assertEquals("学生暂停，标记暂停待排", lessonLog.getRemark());
            assertEquals("web-workbench", lessonLog.getSourceClient());
        }
        assertTrue(lessonMapper.selectById(alreadyPaused.getId()).getPausedPending(), "已暂停待排课次保持不变");
        assertEquals(0, logsOfObject("LESSON", alreadyPaused.getId()).size());
        assertEquals("COMPLETED", lessonMapper.selectById(completed.getId()).getStatus());
        assertFalse(lessonMapper.selectById(completed.getId()).getPausedPending());
        assertEquals("DEFERRED_PENDING", lessonMapper.selectById(deferred.getId()).getStatus());
        assertEquals("CANCELLED", lessonMapper.selectById(dead.getId()).getStatus());
        assertEquals(0, logsOfObject("LESSON", completed.getId()).size());
        assertEquals(0, logsOfObject("LESSON", deferred.getId()).size());

        OperationLog mainLog = singleStudentLog(studentId, "STUDENT_PAUSE");
        assertEquals("ACTIVE", mainLog.getFromStatus());
        assertEquals("PAUSED", mainLog.getToStatus());
        assertEquals("暂停备注", mainLog.getRemark());
        assertEquals(3L, logsOfStudent(studentId).size());
    }

    @Test
    void resumeTurnsPausedPendingLessonsIntoDeferredKeepingBillAndBelongMonth() {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "恢复同学", "PAUSED", chineseId, 20000);
        long studentId = student.getId();
        long courseId = courseOf(studentId, chineseId).getId();
        Lesson paused = insertLesson(TEACHER_A, studentId, courseId, "PENDING", true,
                LocalDate.of(2026, 12, 5), "2026-12", 777L, null, 0);
        Lesson normalPending = insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                LocalDate.of(2026, 12, 6), "2026-12");
        Lesson completed = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                LocalDate.of(2026, 12, 7), "2026-12");

        StudentStateResultVO result = studentStateService.resume(
                TEACHER_A, SourceClient.WEB_ADMIN, studentId, stateRequest("恢复备注"));

        assertEquals("PAUSED", result.fromStatus());
        assertEquals("ACTIVE", result.toStatus());
        assertEquals("在读", result.toStatusLabel());
        assertEquals(List.of(courseId), result.courseIds());
        assertEquals(1, result.affectedLessonCount());
        assertNull(result.settlement());

        assertEquals("ACTIVE", studentMapper.selectById(studentId).getStatus());
        Lesson saved = lessonMapper.selectById(paused.getId());
        assertEquals("DEFERRED_PENDING", saved.getStatus());
        assertFalse(saved.getPausedPending());
        assertNull(saved.getLessonDate());
        assertEquals("2026-12", saved.getBelongMonth(), "belong_month 保持原月");
        assertEquals(777L, saved.getBillId(), "保留原收费单归属");
        assertEquals("PENDING", lessonMapper.selectById(normalPending.getId()).getStatus());
        assertEquals("COMPLETED", lessonMapper.selectById(completed.getId()).getStatus());

        OperationLog lessonLog = logsOfObject("LESSON", paused.getId()).get(0);
        assertEquals("LESSON_PAUSE_RESUME", lessonLog.getAction());
        assertEquals("PENDING", lessonLog.getFromStatus());
        assertEquals("DEFERRED_PENDING", lessonLog.getToStatus());
        assertEquals("暂停恢复，转入顺延待排", lessonLog.getRemark());
        assertEquals(0, logsOfObject("LESSON", normalPending.getId()).size());
        assertEquals(0, logsOfObject("LESSON", completed.getId()).size());

        OperationLog mainLog = singleStudentLog(studentId, "STUDENT_RESUME");
        assertEquals("PAUSED", mainLog.getFromStatus());
        assertEquals("ACTIVE", mainLog.getToStatus());
        assertEquals("恢复备注", mainLog.getRemark());
        assertEquals(2L, logsOfStudent(studentId).size());
    }

    // ------------------------------------------------------------------ reopen

    @Test
    void reopenUpdatesPricesCreatesNextRoundCoursesAndLeavesHistoryUntouched() {
        long chineseId = chineseId();
        long mathId = seedSubject("数学", true, 2).getId();
        long englishId = seedSubject("英语", true, 3).getId();
        Student student = createStudentDirect("复课同学", "WITHDRAWN");
        long studentId = student.getId();
        createPriceDirect(studentId, chineseId, 20000);
        createPriceDirect(studentId, mathId, 15000);
        Course chineseRound1 = createCourseDirect(TEACHER_A, studentId, chineseId, "CLOSED", 1);
        Course chineseRound2 = createCourseDirect(TEACHER_A, studentId, chineseId, "CLOSED", 2);
        Course mathRound1 = createCourseDirect(TEACHER_A, studentId, mathId, "CLOSED", 1);
        Bill oldBill = createBill(TEACHER_A, studentId, "2026-12", 80000, "PAID");
        Lesson oldLesson = insertLesson(TEACHER_A, studentId, chineseRound2.getId(), "PENDING",
                LocalDate.of(2026, 12, 5), "2026-12", oldBill.getId());
        Refund oldRefund = new Refund();
        oldRefund.setTeacherId(TEACHER_A);
        oldRefund.setStudentId(studentId);
        oldRefund.setBillId(oldBill.getId());
        oldRefund.setTotalAmount(10000);
        oldRefund.setStatus("PENDING_REFUND");
        oldRefund.setRemark("旧退费单");
        refundMapper.insert(oldRefund);
        var attachment = createAttachment(TEACHER_A, "/uploads/2026/12/reopen.png");

        StudentStateResultVO result = studentStateService.reopen(
                TEACHER_A, SourceClient.WEB_ADMIN, studentId,
                new StudentReopenRequest(
                        List.of(new PriceItemRequest(chineseId, 22000),
                                new PriceItemRequest(mathId, 16000),
                                new PriceItemRequest(englishId, 18000)),
                        "复课备注", List.of(attachment.getId())));

        assertEquals(studentId, result.studentId());
        assertEquals("WITHDRAWN", result.fromStatus());
        assertEquals("退课", result.fromStatusLabel());
        assertEquals("ACTIVE", result.toStatus());
        assertEquals("在读", result.toStatusLabel());
        assertEquals(3, result.courseIds().size());
        assertEquals(0, result.affectedLessonCount());
        assertNull(result.settlement());

        assertEquals("ACTIVE", studentMapper.selectById(studentId).getStatus());
        Course newChinese = courseOf(studentId, chineseId);
        Course newMath = courseOf(studentId, mathId);
        Course newEnglish = courseOf(studentId, englishId);
        assertEquals(3, newChinese.getRound());
        assertEquals(2, newMath.getRound());
        assertEquals(1, newEnglish.getRound());
        for (Course course : List.of(newChinese, newMath, newEnglish)) {
            assertEquals("ACTIVE", course.getStatus());
            assertEquals(TEACHER_A, course.getTeacherId());
            assertTrue(result.courseIds().contains(course.getId()));
        }

        assertEquals(22000, studentPriceMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.css.student.entity.StudentPrice>()
                        .eq(com.css.student.entity.StudentPrice::getStudentId, studentId)
                        .eq(com.css.student.entity.StudentPrice::getSubjectId, chineseId)).getUnitPrice());
        assertEquals(16000, studentPriceMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.css.student.entity.StudentPrice>()
                        .eq(com.css.student.entity.StudentPrice::getStudentId, studentId)
                        .eq(com.css.student.entity.StudentPrice::getSubjectId, mathId)).getUnitPrice());
        assertEquals(18000, studentPriceMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.css.student.entity.StudentPrice>()
                        .eq(com.css.student.entity.StudentPrice::getStudentId, studentId)
                        .eq(com.css.student.entity.StudentPrice::getSubjectId, englishId)).getUnitPrice());

        // 旧课程/账单/退费单/课次均不追溯修改，不生成课次
        assertEquals("CLOSED", courseMapper.selectById(chineseRound1.getId()).getStatus());
        assertEquals("CLOSED", courseMapper.selectById(chineseRound2.getId()).getStatus());
        assertEquals("CLOSED", courseMapper.selectById(mathRound1.getId()).getStatus());
        Bill savedBill = billMapper.selectById(oldBill.getId());
        assertEquals("PAID", savedBill.getStatus());
        assertEquals(80000, savedBill.getTotalAmount());
        assertEquals("PENDING_REFUND", refundMapper.selectById(oldRefund.getId()).getStatus());
        assertEquals(10000, refundMapper.selectById(oldRefund.getId()).getTotalAmount());
        Lesson savedOldLesson = lessonMapper.selectById(oldLesson.getId());
        assertEquals("PENDING", savedOldLesson.getStatus());
        assertEquals(oldBill.getId(), savedOldLesson.getBillId());
        assertEquals(1L, lessonMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Lesson>()
                        .eq(Lesson::getStudentId, studentId)));

        List<OperationLog> logs = logsOfStudent(studentId);
        assertEquals(1, logs.size());
        OperationLog log = logs.get(0);
        assertEquals("STUDENT_REOPEN", log.getAction());
        assertEquals("WITHDRAWN", log.getFromStatus());
        assertEquals("ACTIVE", log.getToStatus());
        assertEquals("复课备注", log.getRemark());
        assertEquals("web-admin", log.getSourceClient());
        assertEquals(List.of(attachment.getId()), attachmentIdsOfLog(log.getId()));
    }

    // ------------------------------------------------------------------ 非法流转

    @Test
    void allStateActionsRejectIllegalSourceStatesWith42206() {
        long chineseId = chineseId();
        List<PriceItemRequest> validPrices = List.of(new PriceItemRequest(chineseId, 21000));

        // close：仅 ACTIVE 合法
        for (String status : List.of("PAUSED", "CLOSED", "WITHDRAWN")) {
            Student s = createStudentWithCourse(TEACHER_A, "结课非法" + status, status, chineseId, 20000);
            assertCode(expectBiz(() -> studentStateService.close(
                    TEACHER_A, SourceClient.WEB_ADMIN, s.getId(), stateRequest(""))), 42206);
            assertEquals(status, studentMapper.selectById(s.getId()).getStatus());
        }
        // pause：仅 ACTIVE 合法
        for (String status : List.of("PAUSED", "CLOSED", "WITHDRAWN")) {
            Student s = createStudentWithCourse(TEACHER_A, "暂停非法" + status, status, chineseId, 20000);
            assertCode(expectBiz(() -> studentStateService.pause(
                    TEACHER_A, SourceClient.WEB_ADMIN, s.getId(), stateRequest(""))), 42206);
            assertEquals(status, studentMapper.selectById(s.getId()).getStatus());
        }
        // resume：仅 PAUSED 合法
        for (String status : List.of("ACTIVE", "CLOSED", "WITHDRAWN")) {
            Student s = createStudentWithCourse(TEACHER_A, "恢复非法" + status, status, chineseId, 20000);
            assertCode(expectBiz(() -> studentStateService.resume(
                    TEACHER_A, SourceClient.WEB_ADMIN, s.getId(), stateRequest(""))), 42206);
            assertEquals(status, studentMapper.selectById(s.getId()).getStatus());
        }
        // reopen：仅 WITHDRAWN 合法
        for (String status : List.of("ACTIVE", "PAUSED", "CLOSED")) {
            Student s = createStudentWithCourse(TEACHER_A, "复课非法" + status, status, chineseId, 20000);
            assertCode(expectBiz(() -> studentStateService.reopen(
                    TEACHER_A, SourceClient.WEB_ADMIN, s.getId(),
                    new StudentReopenRequest(validPrices, "", List.of()))), 42206);
            assertEquals(status, studentMapper.selectById(s.getId()).getStatus());
        }
        // withdraw：仅 ACTIVE / PAUSED 合法（通过 StudentService 校验）
        for (String status : List.of("CLOSED", "WITHDRAWN")) {
            Student s = createStudentWithCourse(TEACHER_A, "退课非法" + status, status, chineseId, 20000);
            assertCode(expectBiz(() -> studentService.withdraw(
                    TEACHER_A, SourceClient.WEB_ADMIN, s.getId(), stateRequest(""))), 42206);
            assertEquals(status, studentMapper.selectById(s.getId()).getStatus());
        }
    }

    @Test
    void reopenValidatesPricesAndSubjectAvailabilityAtomically() {
        long chineseId = chineseId();
        var disabled = seedSubject("停用学科", false, 9);
        Student student = createStudentWithCourse(TEACHER_A, "复课校验", "WITHDRAWN", chineseId, 20000);
        long studentId = student.getId();

        assertCode(expectBiz(() -> studentStateService.reopen(
                TEACHER_A, SourceClient.WEB_ADMIN, studentId,
                new StudentReopenRequest(List.of(), "", List.of()))), 40001);
        assertCode(expectBiz(() -> studentStateService.reopen(
                TEACHER_A, SourceClient.WEB_ADMIN, studentId,
                new StudentReopenRequest(List.of(new PriceItemRequest(chineseId, 0)), "", List.of()))), 40001);
        assertCode(expectBiz(() -> studentStateService.reopen(
                TEACHER_A, SourceClient.WEB_ADMIN, studentId,
                new StudentReopenRequest(List.of(new PriceItemRequest(chineseId, 9999901)), "", List.of()))), 40001);
        assertCode(expectBiz(() -> studentStateService.reopen(
                TEACHER_A, SourceClient.WEB_ADMIN, studentId,
                new StudentReopenRequest(List.of(new PriceItemRequest(MISSING_ID, 20000)), "", List.of()))), 40401);
        assertCode(expectBiz(() -> studentStateService.reopen(
                TEACHER_A, SourceClient.WEB_ADMIN, studentId,
                new StudentReopenRequest(List.of(new PriceItemRequest(disabled.getId(), 20000)), "", List.of()))), 42201);
        assertCode(expectBiz(() -> studentStateService.reopen(
                TEACHER_A, SourceClient.WEB_ADMIN, studentId,
                new StudentReopenRequest(List.of(new PriceItemRequest(chineseId, 22000),
                        new PriceItemRequest(chineseId, 23000)), "", List.of()))), 40001);

        // 归属：不存在 / 跨教师均 40401
        assertCode(expectBiz(() -> studentStateService.reopen(
                TEACHER_A, SourceClient.WEB_ADMIN, MISSING_ID,
                new StudentReopenRequest(List.of(new PriceItemRequest(chineseId, 21000)), "", List.of()))), 40401);
        assertCode(expectBiz(() -> studentStateService.reopen(
                TEACHER_B, SourceClient.WEB_ADMIN, studentId,
                new StudentReopenRequest(List.of(new PriceItemRequest(chineseId, 21000)), "", List.of()))), 40401);

        // 非法请求不产生任何写入
        assertEquals("WITHDRAWN", studentMapper.selectById(studentId).getStatus());
        assertEquals(1L, courseMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Course>()
                        .eq(Course::getStudentId, studentId)));
        assertEquals(1L, studentPriceMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.css.student.entity.StudentPrice>()
                        .eq(com.css.student.entity.StudentPrice::getStudentId, studentId)));
        assertEquals(0L, logsOfStudent(studentId).size());
    }

    // ------------------------------------------------------------------ 退课回滚一致性

    @Test
    void withdrawRollsBackPartialSettlementWhenUnbilledTaughtLessonHasNoCurrentPrice() {
        long chineseId = chineseId();
        long mathId = seedSubject("数学", true, 2).getId();
        Student student = createStudentWithCourse(TEACHER_A, "退课回滚", "ACTIVE", chineseId, 20000);
        long studentId = student.getId();
        long chineseCourseId = courseOf(studentId, chineseId).getId();
        // 数学课程故意缺少 student_price
        Course mathCourse = createCourseDirect(TEACHER_A, studentId, mathId, "ACTIVE", 1);

        Bill paidBill = createBill(TEACHER_A, studentId, "2026-12", 80000, "PAID");
        createBillItem(paidBill.getId(), chineseId, "NORMAL", "2026-12", 4, 20000);
        Lesson taughtInBill = insertLesson(TEACHER_A, studentId, chineseCourseId, "COMPLETED",
                LocalDate.of(2026, 12, 5), "2026-12", paidBill.getId());
        insertLesson(TEACHER_A, studentId, chineseCourseId, "PENDING",
                LocalDate.of(2026, 12, 6), "2026-12", paidBill.getId());
        // 步骤 3 触发 42210：未计费已上课次所在学科缺少当前单价
        Lesson unbilledTaught = insertLesson(TEACHER_A, studentId, mathCourse.getId(), "COMPLETED",
                LocalDate.of(2027, 1, 3), "2027-01");

        TransactionTemplate nested = new TransactionTemplate(transactionManager);
        nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        BizException ex = assertThrows(BizException.class, () -> nested.executeWithoutResult(status ->
                studentService.withdraw(TEACHER_A, SourceClient.WEB_ADMIN, studentId,
                        stateRequest("退课"))));
        assertCode(ex, 42210);

        // 嵌套事务回滚：学生/课程/收费单/退费单/操作记录/课次均保持原样
        assertEquals("ACTIVE", studentMapper.selectById(studentId).getStatus());
        assertEquals("ACTIVE", courseMapper.selectById(chineseCourseId).getStatus());
        Bill savedBill = billMapper.selectById(paidBill.getId());
        assertEquals("PAID", savedBill.getStatus());
        assertEquals(80000, savedBill.getTotalAmount());
        assertEquals(0L, refundMapper.selectCount(null));
        assertEquals(0L, refundItemMapper.selectCount(null));
        assertEquals(0L, refundPendingMapper.selectCount(null));
        assertEquals(0L, logsOfStudent(studentId).size());
        assertEquals("COMPLETED", lessonMapper.selectById(taughtInBill.getId()).getStatus());
        assertEquals("COMPLETED", lessonMapper.selectById(unbilledTaught.getId()).getStatus());
        assertEquals(paidBill.getId(), lessonMapper.selectById(taughtInBill.getId()).getBillId());
        assertNotNull(courseMapper.selectById(mathCourse.getId()));
    }
}
