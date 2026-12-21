package com.css.billing;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.billing.entity.RefundPending;
import com.css.billing.service.SettlementJob;
import com.css.billing.vo.SettlementResultVO;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.lesson.entity.Lesson;
import com.css.student.entity.Student;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 月初结算（tasks 6.6 / backend-design §5.2）。
 */
@Transactional
class SettlementJobTest extends BillingTestSupport {

    @Autowired private SettlementJob settlementJob;

    private static final YearMonth DEDUCTION_MONTH = YearMonth.of(2026, 12);
    private static final String DEDUCTION_MONTH_STR = "2026-12";
    private static final String BILLING_MONTH_STR = "2027-01";

    @Test
    void convertsPendingDeductionToRefundPendingWithSystemLog() {
        Long teacherId = 21L;
        createTeacher("13900000021", "王老师");
        Student student = createStudent(teacherId, "甲", 20000);
        Lesson partial = createPartialLesson(teacherId, student, DEDUCTION_MONTH_STR,
                LocalDate.of(2026, 12, 15), 15000);

        SettlementResultVO result = settlementJob.settleDeductions(DEDUCTION_MONTH);

        assertEquals(DEDUCTION_MONTH_STR, result.deductionMonth());
        assertEquals(1, result.scannedCount());
        assertEquals(1, result.createdCount());
        assertEquals(1, result.createdIds().size());
        RefundPending pending = refundPendingMapper.selectById(result.createdIds().get(0));
        assertNotNull(pending);
        assertEquals(teacherId, pending.getTeacherId());
        assertEquals(student.getId(), pending.getStudentId());
        assertEquals(partial.getId(), pending.getSourceLessonId());
        assertEquals(DEDUCTION_MONTH_STR, pending.getSourceMonth());
        assertEquals(15000, pending.getAmount());
        assertEquals("PENDING", pending.getStatus());
        assertEquals("UNBILLED_REFUND", lessonMapper.selectById(partial.getId()).getDeductionState());
        assertEquals(1, logs(teacherId, student.getId(), OperationObjectType.REFUND_PENDING, pending.getId()).size());
        assertEquals(SourceClient.SYSTEM.getCode(),
                logs(teacherId, student.getId(), OperationObjectType.REFUND_PENDING, pending.getId())
                        .get(0).getSourceClient());
        assertEquals(OperationAction.REFUND_PENDING_GENERATE.getCode(),
                logs(teacherId, student.getId(), OperationObjectType.REFUND_PENDING, pending.getId())
                        .get(0).getAction());
    }

    @Test
    void rerunDoesNotDuplicate() {
        Long teacherId = 22L;
        createTeacher("13900000022", "王老师");
        Student student = createStudent(teacherId, "乙", 20000);
        createPartialLesson(teacherId, student, DEDUCTION_MONTH_STR, LocalDate.of(2026, 12, 15), 15000);

        settlementJob.settleDeductions(DEDUCTION_MONTH);
        SettlementResultVO again = settlementJob.settleDeductions(DEDUCTION_MONTH);

        assertEquals(0, again.scannedCount());
        assertEquals(0, again.createdCount());
        assertEquals(1, refundPendingMapper.selectCount(new LambdaQueryWrapper<RefundPending>()
                .eq(RefundPending::getTeacherId, teacherId)));
    }

    @Test
    void billedDeductionIsNotConverted() {
        Long teacherId = 23L;
        createTeacher("13900000023", "王老师");
        Student student = createStudent(teacherId, "丙", 20000);
        Lesson lesson = createPartialLesson(teacherId, student, DEDUCTION_MONTH_STR,
                LocalDate.of(2026, 12, 15), 15000);
        lesson.setDeductionState("BILLED");
        lessonMapper.updateById(lesson);

        SettlementResultVO result = settlementJob.settleDeductions(DEDUCTION_MONTH);

        assertEquals(0, result.scannedCount());
        assertEquals(0, result.createdCount());
        assertTrue(result.createdIds().isEmpty());
    }

    @Test
    void skipsWhenBillingMonthBillExists() {
        Long teacherId = 24L;
        createTeacher("13900000024", "王老师");
        Student student = createStudent(teacherId, "丁", 20000);
        createPartialLesson(teacherId, student, DEDUCTION_MONTH_STR, LocalDate.of(2026, 12, 15), 15000);
        createBill(teacherId, student, BILLING_MONTH_STR, 20000, "UNPAID", null);

        SettlementResultVO result = settlementJob.settleDeductions(DEDUCTION_MONTH);

        assertEquals(1, result.scannedCount(), "仍扫描到 PENDING 折价");
        assertEquals(0, result.createdCount(), "次月已有账单时跳过");
        assertEquals(0, refundPendingMapper.selectCount(new LambdaQueryWrapper<RefundPending>()
                .eq(RefundPending::getTeacherId, teacherId)));
    }
}
