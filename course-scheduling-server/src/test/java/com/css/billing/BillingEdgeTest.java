package com.css.billing;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillDeduction;
import com.css.billing.entity.BillItem;
import com.css.billing.entity.Refund;
import com.css.billing.entity.RefundItem;
import com.css.billing.service.BillingService;
import com.css.billing.service.RefundService;
import com.css.billing.vo.BillGenerateEntryVO;
import com.css.billing.vo.BillGenerateResultVO;
import com.css.common.enums.BillGenerateAction;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.log.vo.OperationLogRow;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.lesson.entity.Lesson;
import com.css.student.entity.Student;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 计费/退费边界补测（backend-design §5.1 / api-contract §9–§10）：
 * <ul>
 *   <li>UNPAID 合并时往月补计行按 (学科, 来源月) 并入既有行并沿用行内单价快照；</li>
 *   <li>当月账单已收跳过时，不消耗往月待入账折价，留待下月账单扣减；</li>
 *   <li>generateForMonth 空入参 40001；</li>
 *   <li>同一收费单重复生成退费单幂等（含日志备注空值回退）；</li>
 *   <li>标记已收/已退的收款/到账日期必填、不得晚于今天，今天为合法边界。</li>
 * </ul>
 */
@Transactional
class BillingEdgeTest extends BillingTestSupport {

    @Autowired private BillingService billingService;
    @Autowired private RefundService refundService;

    // ------------------------------------------------------------------ 合并重算

    @Test
    void unpaidMergeAggregatesPriorMonthLessonsIntoExistingLockedRows() {
        Long teacherId = 61L;
        createTeacher("13900000061", "王老师");
        Student student = createStudent(teacherId, "甲", 20000);
        String month = "2027-02";
        String priorMonth = "2027-01";

        Bill bill = createBill(teacherId, student, month, 34000, "UNPAID", null);
        createBillItem(bill.getId(), 19000, 1, "NORMAL", month);
        createBillItem(bill.getId(), 15000, 1, "PRIOR_MONTH", priorMonth);
        Lesson currentLesson = createLesson(teacherId, student, month, LocalDate.of(2027, 2, 5), "PENDING");
        Lesson priorLesson = createLesson(teacherId, student, priorMonth, LocalDate.of(2027, 1, 20), "PENDING");

        BillGenerateResultVO result = billingService.generateForMonth(teacherId, YearMonth.of(2027, 2));

        assertEquals(1, result.entries().size());
        BillGenerateEntryVO entry = result.entries().get(0);
        assertEquals(BillGenerateAction.UPDATED.getCode(), entry.action());
        assertEquals(68000, entry.totalAmount(), "既有 NORMAL/PRIOR 行均沿用锁定单价并累加");

        BillItem normal = itemOf(bill.getId(), 1L, "NORMAL", month);
        assertEquals(2, normal.getLessonCount());
        assertEquals(19000, normal.getUnitPrice(), "已有行沿用行内单价快照");
        assertEquals(38000, normal.getSubtotal());
        BillItem prior = itemOf(bill.getId(), 1L, "PRIOR_MONTH", priorMonth);
        assertEquals(2, prior.getLessonCount());
        assertEquals(15000, prior.getUnitPrice(), "往月补计行同样沿用快照单价");
        assertEquals(30000, prior.getSubtotal());
        assertEquals(bill.getId(), lessonMapper.selectById(currentLesson.getId()).getBillId());
        assertEquals(bill.getId(), lessonMapper.selectById(priorLesson.getId()).getBillId());

        List<OperationLogRow> logs = logs(teacherId, student.getId(), OperationObjectType.BILL, bill.getId());
        assertEquals(OperationAction.BILL_RECALCULATE.getCode(), logs.get(0).getAction());
        assertTrue(logs.get(0).getExtra().contains("\"priorLessons\":1"));
    }

    // ------------------------------------------------------------------ 已收跳过与折价

    @Test
    void paidBillSkipDoesNotConsumeAgedDeductionUntilNextBill() {
        Long teacherId = 62L;
        createTeacher("13900000062", "王老师");
        Student student = createStudent(teacherId, "乙", 20000);
        String prev = "2027-02";
        String month = "2027-03";
        String next = "2027-04";

        // 上月已收账单 + 其名下待入账折价
        Bill priorPaid = createBill(teacherId, student, prev, 20000, "PAID", LocalDate.of(2027, 2, 10));
        createBillItem(priorPaid.getId(), 20000, 1, "NORMAL", prev);
        Lesson partial = createPartialLesson(teacherId, student, prev, LocalDate.of(2027, 2, 15), 5000);
        partial.setBillId(priorPaid.getId());
        lessonMapper.updateById(partial);

        // 本月已收账单 + 本月新加未计费课次（触发 SKIPPED_PAID 分支）
        Bill monthPaid = createBill(teacherId, student, month, 20000, "PAID", LocalDate.of(2027, 3, 10));
        createBillItem(monthPaid.getId(), 20000, 1, "NORMAL", month);
        Lesson skippedLesson = createLesson(teacherId, student, month, LocalDate.of(2027, 3, 20), "PENDING");

        BillGenerateResultVO skipped = billingService.generateForMonth(teacherId, YearMonth.of(2027, 3));
        assertEquals(BillGenerateAction.SKIPPED_PAID.getCode(), skipped.entries().get(0).action());
        assertEquals(20000, skipped.entries().get(0).totalAmount());
        assertEquals("PENDING", lessonMapper.selectById(partial.getId()).getDeductionState(),
                "已收跳过的当月账单不得消耗往月待入账折价");
        assertEquals(0L, billDeductionMapper.selectCount(new LambdaQueryWrapper<BillDeduction>()
                .eq(BillDeduction::getStudentId, student.getId())));
        assertNull(lessonMapper.selectById(skippedLesson.getId()).getBillId(),
                "已收跳过后新增课次保持未计费");
        assertEquals(0, logs(teacherId, student.getId(), OperationObjectType.BILL, monthPaid.getId()).size());

        // 下月：本月未计费课次往月补计 + 上月折价一次性入账
        Lesson nextLesson = createLesson(teacherId, student, next, LocalDate.of(2027, 4, 5), "PENDING");
        BillGenerateResultVO nextResult = billingService.generateForMonth(teacherId, YearMonth.of(2027, 4));
        assertEquals(BillGenerateAction.CREATED.getCode(), nextResult.entries().get(0).action());
        assertEquals(35000, nextResult.entries().get(0).totalAmount(), "20000 补计 + 20000 当月 - 5000 折价");

        Bill nextBill = billOf(teacherId, student.getId(), next);
        BillItem normal = itemOf(nextBill.getId(), 1L, "NORMAL", next);
        assertEquals(1, normal.getLessonCount());
        assertEquals(20000, normal.getUnitPrice());
        BillItem prior = itemOf(nextBill.getId(), 1L, "PRIOR_MONTH", month);
        assertEquals(1, prior.getLessonCount());
        assertEquals(20000, prior.getUnitPrice());
        List<BillDeduction> deductions = billDeductionMapper.selectList(new LambdaQueryWrapper<BillDeduction>()
                .eq(BillDeduction::getBillId, nextBill.getId()));
        assertEquals(1, deductions.size());
        assertEquals(5000, deductions.get(0).getDeductionAmount());
        assertEquals(prev, deductions.get(0).getSourceMonth());
        assertEquals(partial.getId(), deductions.get(0).getLessonId());
        assertEquals("BILLED", lessonMapper.selectById(partial.getId()).getDeductionState());
        assertEquals(nextBill.getId(), lessonMapper.selectById(nextLesson.getId()).getBillId());
        assertEquals(nextBill.getId(), lessonMapper.selectById(skippedLesson.getId()).getBillId());
    }

    // ------------------------------------------------------------------ 空入参

    @Test
    void generateForMonthRejectsNullTeacherOrMonthWith40001() {
        BizException nullTeacher = assertThrows(BizException.class,
                () -> billingService.generateForMonth(null, YearMonth.of(2027, 1)));
        assertEquals(ErrorCode.PARAM_INVALID, nullTeacher.getErrorCode());
        BizException nullMonth = assertThrows(BizException.class,
                () -> billingService.generateForMonth(1L, null));
        assertEquals(ErrorCode.PARAM_INVALID, nullMonth.getErrorCode());
    }

    // ------------------------------------------------------------------ 退费单幂等与日志回退

    @Test
    void refundCreateIsIdempotentPerBillAndFallsBackToRefundRemarkForLog() {
        Long teacherId = 64L;
        createTeacher("13900000064", "王老师");
        Student student = createStudent(teacherId, "丙", 20000);

        Bill bill1 = createBill(teacherId, student, "2027-05", 40000, "PAID", LocalDate.of(2027, 5, 10));
        RefundItem firstItem = refundItem(40000);
        Refund first = refundService.createRefund(teacherId, student.getId(), bill1,
                List.of(firstItem), "退费备注", "日志备注", SourceClient.WEB_ADMIN);
        // 再次为同一收费单生成：返回原单，不改金额/备注，不重复明细与日志
        RefundItem secondItem = refundItem(60000);
        Refund second = refundService.createRefund(teacherId, student.getId(), bill1,
                List.of(secondItem), "第二次", "第二次日志", SourceClient.WEB_ADMIN);

        assertEquals(first.getId(), second.getId());
        assertEquals(40000, second.getTotalAmount());
        assertEquals("退费备注", second.getRemark());
        assertEquals(1L, refundMapper.selectCount(new LambdaQueryWrapper<Refund>()
                .eq(Refund::getBillId, bill1.getId())));
        List<RefundItem> storedItems = refundItemMapper.selectList(new LambdaQueryWrapper<RefundItem>()
                .eq(RefundItem::getRefundId, first.getId()));
        assertEquals(1, storedItems.size(), "重复生成不得追加退费明细");
        assertEquals(2, storedItems.get(0).getLessonCount());
        assertEquals(40000, storedItems.get(0).getSubtotal());

        List<OperationLogRow> logs = logs(teacherId, student.getId(), OperationObjectType.REFUND, first.getId());
        assertEquals(1, logs.size());
        assertEquals(OperationAction.REFUND_GENERATE.getCode(), logs.get(0).getAction());
        assertEquals("日志备注", logs.get(0).getRemark());

        // 日志备注为空白时回退为退费单备注
        Bill bill2 = createBill(teacherId, student, "2027-06", 20000, "PAID", LocalDate.of(2027, 6, 10));
        Refund fallback = refundService.createRefund(teacherId, student.getId(), bill2,
                List.of(refundItem(20000)), "仅退费备注", "   ", SourceClient.WEB_ADMIN);
        List<OperationLogRow> fallbackLogs = logs(teacherId, student.getId(),
                OperationObjectType.REFUND, fallback.getId());
        assertEquals(1, fallbackLogs.size());
        assertEquals("仅退费备注", fallbackLogs.get(0).getRemark());
    }

    // ------------------------------------------------------------------ 收款/到账日期校验

    @Test
    void markPaidAndMarkRefundedValidateRequiredDatesFutureAndTodayBoundary() throws Exception {
        Long teacherId = 65L;
        createTeacher("13900000065", "王老师");
        Student student = createStudent(teacherId, "丁", 20000);

        // 标记已收：日期必填
        Bill unpaid = createBill(teacherId, student, "2027-07", 20000, "UNPAID", null);
        JsonNode missingPaidDate = jsonOf(postJson(teacherId,
                "/api/bills/" + unpaid.getId() + "/mark-paid", Map.of(), SOURCE));
        assertEquals(40001, missingPaidDate.get("code").asInt());
        assertTrue(hasFieldError(missingPaidDate, "paidDate"), "缺少收款日期应报 paidDate 字段错误");
        assertEquals("UNPAID", billMapper.selectById(unpaid.getId()).getStatus());

        // 标记已退：日期必填、不得晚于今天
        Bill paidForRefund = createBill(teacherId, student, "2027-08", 40000, "PAID", LocalDate.of(2027, 8, 1));
        Refund refund = createRefund(teacherId, student, paidForRefund, 40000, "PENDING_REFUND", null);

        JsonNode missingRefundDate = jsonOf(postJson(teacherId,
                "/api/refunds/" + refund.getId() + "/mark-refunded", Map.of(), SOURCE));
        assertEquals(40001, missingRefundDate.get("code").asInt());
        assertTrue(hasFieldError(missingRefundDate, "refundDate"));

        JsonNode futureRefundDate = jsonOf(postJson(teacherId,
                "/api/refunds/" + refund.getId() + "/mark-refunded",
                Map.of("refundDate", "2099-01-01"), SOURCE));
        assertEquals(40001, futureRefundDate.get("code").asInt());
        assertTrue(hasFieldError(futureRefundDate, "refundDate"));
        Refund stillPending = refundMapper.selectById(refund.getId());
        assertEquals("PENDING_REFUND", stillPending.getStatus());
        assertNull(stillPending.getRefundDate());

        // 到账日期等于今天为合法边界
        Bill paidForToday = createBill(teacherId, student, "2027-09", 30000, "PAID", LocalDate.of(2027, 9, 1));
        Refund todayRefund = createRefund(teacherId, student, paidForToday, 30000, "PENDING_REFUND", null);
        String today = DateTimeUtil.today().toString();
        JsonNode marked = jsonOf(postJson(teacherId,
                "/api/refunds/" + todayRefund.getId() + "/mark-refunded",
                Map.of("refundDate", today), SOURCE));
        assertEquals(0, marked.get("code").asInt(), "今天作为实际到账日应允许: " + marked);
        assertEquals("REFUNDED", marked.at("/data/status").asText());
        assertEquals(today, marked.at("/data/refundDate").asText());
        assertEquals("系统摘要", marked.at("/data/remark").asText(), "未传备注时保留原退费单备注");
    }

    // ------------------------------------------------------------------ 辅助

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

    private RefundItem refundItem(int subtotal) {
        RefundItem item = new RefundItem();
        item.setSubjectId(1L);
        item.setLessonCount(2);
        item.setUnitPrice(subtotal / 2);
        item.setSubtotal(subtotal);
        return item;
    }

    private boolean hasFieldError(JsonNode root, String field) {
        for (JsonNode error : root.path("data").path("fieldErrors")) {
            if (field.equals(error.path("field").asText())) {
                return true;
            }
        }
        return false;
    }
}
