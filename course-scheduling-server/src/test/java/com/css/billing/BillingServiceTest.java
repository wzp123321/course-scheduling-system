package com.css.billing;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillDeduction;
import com.css.billing.entity.BillItem;
import com.css.billing.service.BillingService;
import com.css.billing.vo.BillGenerateEntryVO;
import com.css.billing.vo.BillGenerateResultVO;
import com.css.common.enums.BillGenerateAction;
import com.css.common.enums.BillStatus;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.log.vo.OperationLogRow;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.lesson.entity.Lesson;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BillingService.generateForMonth 全分支单测（tasks 6.4 / backend-design §5.1）。
 */
@Transactional
class BillingServiceTest extends BillingTestSupport {

    @Autowired private BillingService billingService;

    private static final YearMonth M = YearMonth.of(2026, 12);
    private static final YearMonth NEXT = YearMonth.of(2027, 1);
    private static final String M_STR = "2026-12";
    private static final String NEXT_STR = "2027-01";

    @Test
    void createsBillWithSnapshotWriteBackAndGenerateLog() {
        Long teacherId = 11L;
        createTeacher("13900000011", "王老师");
        Student student = createStudent(teacherId, "甲", 20000);
        createLesson(teacherId, student, M_STR, LocalDate.of(2026, 12, 3), "PENDING");
        createLesson(teacherId, student, M_STR, LocalDate.of(2026, 12, 10), "COMPLETED");

        BillGenerateResultVO result = billingService.generateForMonth(teacherId, M);

        assertEquals(1, result.entries().size());
        BillGenerateEntryVO entry = result.entries().get(0);
        assertEquals(BillGenerateAction.CREATED.getCode(), entry.action());
        assertEquals(40000, entry.totalAmount());
        assertEquals(BillStatus.UNPAID.getCode(), entry.status());

        Bill bill = billOf(teacherId, student.getId(), M_STR);
        assertNotNull(bill);
        assertEquals(40000, bill.getTotalAmount());
        List<BillItem> items = billItemMapper.selectList(new LambdaQueryWrapper<BillItem>()
                .eq(BillItem::getBillId, bill.getId()));
        assertEquals(1, items.size());
        assertEquals("NORMAL", items.get(0).getItemType());
        assertEquals(2, items.get(0).getLessonCount());
        assertEquals(20000, items.get(0).getUnitPrice());
        assertEquals(M_STR, items.get(0).getSourceMonth());

        for (Lesson lesson : lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId))) {
            assertEquals(bill.getId(), lesson.getBillId(), "课次应回写 bill_id");
        }
        List<OperationLogRow> logs = logs(teacherId, student.getId(), OperationObjectType.BILL, bill.getId());
        assertEquals(1, logs.size());
        assertEquals(OperationAction.BILL_GENERATE.getCode(), logs.get(0).getAction());
        assertNull(logs.get(0).getFromStatus());
        assertEquals(BillStatus.UNPAID.getCode(), logs.get(0).getToStatus());
        assertTrue(logs.get(0).getExtra().contains("\"totalAmount\":40000"));
    }

    @Test
    void unpaidMergeKeepsLockedPriceAndUsesCurrentPriceForNewLine() {
        Long teacherId = 12L;
        createTeacher("13900000012", "王老师");
        Student student = createStudent(teacherId, "乙", 20000);
        var subject2 = createSubject("数学");
        addCourseWithPrice(teacherId, student, subject2.getId(), 30000);

        Bill bill = createBill(teacherId, student, M_STR, 20000, BillStatus.UNPAID.getCode(), null);
        createBillItem(bill.getId(), 20000, 1, "NORMAL", M_STR);
        createLesson(teacherId, student, M_STR, LocalDate.of(2026, 12, 4), "PENDING");
        Lesson mathLesson = createLesson(teacherId, student, M_STR, LocalDate.of(2026, 12, 5), "PENDING");
        mathLesson.setCourseId(courseMapper.selectList(new LambdaQueryWrapper<com.css.student.entity.Course>()
                .eq(com.css.student.entity.Course::getStudentId, student.getId())
                .eq(com.css.student.entity.Course::getSubjectId, subject2.getId())).get(0).getId());
        lessonMapper.updateById(mathLesson);

        // 涨价只影响新建行；已有行沿用快照
        StudentPrice price = studentPriceMapper.selectList(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, student.getId())
                .eq(StudentPrice::getSubjectId, 1L)).get(0);
        price.setUnitPrice(25000);
        studentPriceMapper.updateById(price);

        BillGenerateResultVO result = billingService.generateForMonth(teacherId, M);

        assertEquals(BillGenerateAction.UPDATED.getCode(), result.entries().get(0).action());
        assertEquals(70000, result.entries().get(0).totalAmount());
        BillItem chinese = itemOf(bill.getId(), 1L, "NORMAL", M_STR);
        assertEquals(2, chinese.getLessonCount());
        assertEquals(20000, chinese.getUnitPrice(), "已有行沿用锁定单价");
        assertEquals(40000, chinese.getSubtotal());
        BillItem math = itemOf(bill.getId(), subject2.getId(), "NORMAL", M_STR);
        assertEquals(30000, math.getUnitPrice(), "新建行用当前单价");
        List<OperationLogRow> logs = logs(teacherId, student.getId(), OperationObjectType.BILL, bill.getId());
        assertEquals(OperationAction.BILL_RECALCULATE.getCode(), logs.get(0).getAction());
        assertTrue(logs.get(0).getExtra().contains("\"oldTotalAmount\":20000"));
        assertTrue(logs.get(0).getExtra().contains("\"newTotalAmount\":70000"));
    }

    @Test
    void paidBillSkippedAndNewLessonsBecomePriorMonthInNextBill() {
        Long teacherId = 13L;
        createTeacher("13900000013", "王老师");
        Student student = createStudent(teacherId, "丙", 20000);
        Bill paidBill = createBill(teacherId, student, M_STR, 20000, BillStatus.PAID.getCode(),
                LocalDate.of(2026, 12, 20));
        createBillItem(paidBill.getId(), 20000, 1, "NORMAL", M_STR);

        Lesson lateLesson = createLesson(teacherId, student, M_STR, LocalDate.of(2026, 12, 28), "PENDING");
        BillGenerateResultVO skipped = billingService.generateForMonth(teacherId, M);
        assertEquals(BillGenerateAction.SKIPPED_PAID.getCode(), skipped.entries().get(0).action());
        assertEquals(paidBill.getId(), skipped.entries().get(0).billId());
        assertNull(lessonMapper.selectById(lateLesson.getId()).getBillId(), "已收跳过后课次保持未计费");
        assertTrue(logs(teacherId, student.getId(), OperationObjectType.BILL, paidBill.getId()).isEmpty());

        createLesson(teacherId, student, NEXT_STR, LocalDate.of(2027, 1, 6), "PENDING");
        BillGenerateResultVO next = billingService.generateForMonth(teacherId, NEXT);
        assertEquals(BillGenerateAction.CREATED.getCode(), next.entries().get(0).action());
        Bill nextBill = billOf(teacherId, student.getId(), NEXT_STR);
        assertEquals(40000, nextBill.getTotalAmount());
        BillItem normal = itemOf(nextBill.getId(), 1L, "NORMAL", NEXT_STR);
        assertEquals(1, normal.getLessonCount());
        BillItem prior = itemOf(nextBill.getId(), 1L, "PRIOR_MONTH", M_STR);
        assertEquals(1, prior.getLessonCount());
        assertEquals(20000, prior.getUnitPrice());
        assertEquals(nextBill.getId(), lessonMapper.selectById(lateLesson.getId()).getBillId());

        Bill unchanged = billMapper.selectById(paidBill.getId());
        assertEquals(BillStatus.PAID.getCode(), unchanged.getStatus());
        assertEquals(20000, unchanged.getTotalAmount());
    }

    @Test
    void consumesPriorMonthDeductionAndIsIdempotentOnRerun() {
        Long teacherId = 14L;
        createTeacher("13900000014", "王老师");
        Student student = createStudent(teacherId, "丁", 20000);
        Bill priorBill = createBill(teacherId, student, M_STR, 20000, BillStatus.PAID.getCode(),
                LocalDate.of(2026, 12, 20));
        createBillItem(priorBill.getId(), 20000, 1, "NORMAL", M_STR);
        Lesson partial = createPartialLesson(teacherId, student, M_STR, LocalDate.of(2026, 12, 15), 5000);
        partial.setBillId(priorBill.getId());
        lessonMapper.updateById(partial);
        createLesson(teacherId, student, NEXT_STR, LocalDate.of(2027, 1, 7), "PENDING");

        BillGenerateResultVO first = billingService.generateForMonth(teacherId, NEXT);
        assertEquals(15000, first.entries().get(0).totalAmount());
        Bill bill = billOf(teacherId, student.getId(), NEXT_STR);
        List<BillDeduction> deductions = billDeductionMapper.selectList(new LambdaQueryWrapper<BillDeduction>()
                .eq(BillDeduction::getBillId, bill.getId()));
        assertEquals(1, deductions.size());
        assertEquals(5000, deductions.get(0).getDeductionAmount());
        assertEquals(M_STR, deductions.get(0).getSourceMonth());
        assertEquals("BILLED", lessonMapper.selectById(partial.getId()).getDeductionState());

        BillGenerateResultVO again = billingService.generateForMonth(teacherId, NEXT);
        assertTrue(again.entries().isEmpty(), "重复调用无新账单");
        assertEquals(1, billDeductionMapper.selectCount(new LambdaQueryWrapper<BillDeduction>()
                .eq(BillDeduction::getBillId, bill.getId())));
        assertEquals(1, logs(teacherId, student.getId(), OperationObjectType.BILL, bill.getId()).size());
    }

    @Test
    void revivesCancelledBillAndRebuildsLines() {
        Long teacherId = 15L;
        createTeacher("13900000015", "王老师");
        Student student = createStudent(teacherId, "戊", 18000);
        Bill cancelled = createBill(teacherId, student, M_STR, 99999, BillStatus.CANCELLED.getCode(), null);
        createBillItem(cancelled.getId(), 18000, 5, "NORMAL", M_STR);
        createLesson(teacherId, student, M_STR, LocalDate.of(2026, 12, 8), "PENDING");

        BillGenerateResultVO result = billingService.generateForMonth(teacherId, M);
        assertEquals(BillGenerateAction.REVIVED.getCode(), result.entries().get(0).action());
        Bill revived = billMapper.selectById(cancelled.getId());
        assertEquals(BillStatus.UNPAID.getCode(), revived.getStatus());
        assertNull(revived.getPaidDate());
        assertEquals(18000, revived.getTotalAmount());
        List<BillItem> items = billItemMapper.selectList(new LambdaQueryWrapper<BillItem>()
                .eq(BillItem::getBillId, cancelled.getId()));
        assertEquals(1, items.size());
        assertEquals(1, items.get(0).getLessonCount());
        List<OperationLogRow> logs = logs(teacherId, student.getId(), OperationObjectType.BILL, cancelled.getId());
        assertEquals(OperationAction.BILL_REVIVE.getCode(), logs.get(0).getAction());
        assertEquals(BillStatus.CANCELLED.getCode(), logs.get(0).getFromStatus());
    }

    @Test
    void totalNeverNegativeWhenDeductionExceedsItems() {
        Long teacherId = 16L;
        createTeacher("13900000016", "王老师");
        Student student = createStudent(teacherId, "己", 10000);
        Bill priorBill = createBill(teacherId, student, M_STR, 10000, BillStatus.PAID.getCode(),
                LocalDate.of(2026, 12, 20));
        createBillItem(priorBill.getId(), 10000, 1, "NORMAL", M_STR);
        Lesson partial = createPartialLesson(teacherId, student, M_STR, LocalDate.of(2026, 12, 15), 50000);
        partial.setBillId(priorBill.getId());
        lessonMapper.updateById(partial);
        createLesson(teacherId, student, NEXT_STR, LocalDate.of(2027, 1, 9), "PENDING");

        BillGenerateResultVO result = billingService.generateForMonth(teacherId, NEXT);
        assertEquals(0, result.entries().get(0).totalAmount());
        assertEquals(0, billOf(teacherId, student.getId(), NEXT_STR).getTotalAmount());
    }

    @Test
    void missingPriceThrows42210() {
        Long teacherId = 17L;
        createTeacher("13900000017", "王老师");
        Student student = createStudent(teacherId, "庚", 20000);
        studentPriceMapper.delete(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, student.getId()));
        createLesson(teacherId, student, M_STR, LocalDate.of(2026, 12, 9), "PENDING");

        BizException ex = assertThrows(BizException.class, () -> billingService.generateForMonth(teacherId, M));
        assertEquals(ErrorCode.PRICE_MISSING, ex.getErrorCode());
    }

    @Test
    void emptyWhenNoUnbilledLessons() {
        Long teacherId = 18L;
        createTeacher("13900000018", "王老师");
        Student student = createStudent(teacherId, "辛", 20000);
        createLesson(teacherId, student, M_STR, LocalDate.of(2026, 12, 9), "CANCELLED");
        assertTrue(billingService.generateForMonth(teacherId, M).entries().isEmpty());
    }

    // ------------------------------------------------------------------ helpers

    private Bill billOf(Long teacherId, Long studentId, String month) {
        Bill bill = billMapper.selectOne(new LambdaQueryWrapper<Bill>()
                .eq(Bill::getTeacherId, teacherId)
                .eq(Bill::getStudentId, studentId)
                .eq(Bill::getMonth, month)
                .last("LIMIT 1"));
        assertNotNull(bill);
        return bill;
    }

    private BillItem itemOf(Long billId, Long subjectId, String itemType, String sourceMonth) {
        BillItem item = billItemMapper.selectOne(new LambdaQueryWrapper<BillItem>()
                .eq(BillItem::getBillId, billId)
                .eq(BillItem::getSubjectId, subjectId)
                .eq(BillItem::getItemType, itemType)
                .eq(BillItem::getSourceMonth, sourceMonth)
                .last("LIMIT 1"));
        assertNotNull(item);
        return item;
    }
}
