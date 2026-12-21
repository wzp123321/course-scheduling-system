package com.css.student;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillItem;
import com.css.billing.entity.Refund;
import com.css.billing.entity.RefundItem;
import com.css.billing.entity.RefundPending;
import com.css.common.log.entity.OperationLog;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.student.entity.Student;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 退课结算补测（tasks 6.8 / api-contract §5.6）：
 * <ul>
 *   <li>PAID + PAID + UNPAID 多账单跨月：每张已收账单独立按未上节数生成退费单并保留单价快照，
 *       未收账单按已上重算，同时未入账折价转未挂账退款；</li>
 *   <li>PAID 账单已完成全部课次（未上 0 节）不生成退费单、原单原金额不变；</li>
 *   <li>PAUSED 学生退课仍可结算已收账单。</li>
 * </ul>
 */
@Transactional
class StudentWithdrawSettlementTest extends StudentStateTestSupport {

    // ------------------------------------------------------------------ 多账单跨月

    @Test
    void withdrawSettlesPaidAndUnpaidBillsAcrossMonthsAndConsumesPendingDeduction() throws Exception {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "跨月退课", "ACTIVE", chineseId, 20000);
        long studentId = student.getId();
        long courseId = courseOf(studentId, chineseId).getId();
        YearMonth current = DateTimeUtil.currentMonth();
        YearMonth monthA = current.minusMonths(2);
        YearMonth monthB = current.minusMonths(1);
        String a = MonthUtil.format(monthA);
        String b = MonthUtil.format(monthB);
        String c = MonthUtil.format(current);

        // 已收账单 A：3 节 × 20000；已上 2 节（1 完成 + 1 部分），未上 1 节 → 退 20000
        Bill paidA = createBill(TEACHER_A, studentId, a, 60000, "PAID");
        BillItem itemA = createBillItem(paidA.getId(), chineseId, "NORMAL", a, 3, 20000);
        Lesson taughtA = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                monthA.atDay(5), a, paidA.getId());
        Lesson partialA = insertLesson(TEACHER_A, studentId, courseId, "PARTIAL", false,
                monthA.atDay(6), a, paidA.getId(), "PENDING", 5000);
        Lesson pendingA = insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                monthA.atDay(7), a, paidA.getId());

        // 已收账单 B：2 节 × 18000（快照单价与当前 20000 不同）；已上 1 节 → 退 18000
        Bill paidB = createBill(TEACHER_A, studentId, b, 36000, "PAID");
        BillItem itemB = createBillItem(paidB.getId(), chineseId, "NORMAL", b, 2, 18000);
        Lesson taughtB = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                monthB.atDay(5), b, paidB.getId());
        Lesson pendingB = insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                monthB.atDay(6), b, paidB.getId());

        // 未收账单 C：4 节 × 20000；已上 1 节 → 保留未收并按已上重算为 20000
        Bill unpaidC = createBill(TEACHER_A, studentId, c, 80000, "UNPAID");
        BillItem itemC = createBillItem(unpaidC.getId(), chineseId, "NORMAL", c, 4, 20000);
        Lesson taughtC = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                current.atDay(1), c, unpaidC.getId());
        Lesson pendingC = insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                current.atDay(2), c, unpaidC.getId());

        JsonNode data = dataOf(postAction(TEACHER_A, studentId, "withdraw",
                Map.of("remark", "跨月退课备注")));

        assertEquals("WITHDRAWN", data.get("toStatus").asText());
        assertEquals(7, data.get("affectedLessonCount").asInt());

        JsonNode settlement = data.get("settlement");
        JsonNode refunds = settlement.get("refunds");
        assertEquals(2, refunds.size(), "两张已收账单各生成一张退费单");
        assertEquals(paidA.getId(), refunds.get(0).get("billId").asLong(), "按账单月份升序结算");
        assertEquals(a, refunds.get(0).get("billMonth").asText());
        assertEquals(20000, refunds.get(0).get("totalAmount").asInt());
        assertEquals(paidB.getId(), refunds.get(1).get("billId").asLong());
        assertEquals(b, refunds.get(1).get("billMonth").asText());
        assertEquals(18000, refunds.get(1).get("totalAmount").asInt());

        assertEquals(0, settlement.get("cancelledBillIds").size());
        JsonNode recalculated = settlement.get("recalculatedBills");
        assertEquals(1, recalculated.size());
        assertEquals(unpaidC.getId(), recalculated.get(0).get("billId").asLong());
        assertEquals(c, recalculated.get(0).get("month").asText());
        assertEquals(80000, recalculated.get(0).get("oldTotalAmount").asInt());
        assertEquals(20000, recalculated.get(0).get("newTotalAmount").asInt());
        assertEquals(1, recalculated.get(0).get("items").size());
        assertEquals(1, recalculated.get(0).get("items").get(0).get("lessonCount").asInt());
        assertEquals(20000, recalculated.get(0).get("items").get(0).get("subtotal").asInt());

        assertEquals(7, settlement.get("voidedLessonCount").asInt());
        assertEquals(0, settlement.get("offlineCollectLessons").size());
        assertEquals(1, settlement.get("refundPendingIds").size());

        // 已收原单与快照不变，未收单重算但仍为未收且无收款日期
        Bill savedPaidA = billMapper.selectById(paidA.getId());
        assertEquals("PAID", savedPaidA.getStatus());
        assertEquals(60000, savedPaidA.getTotalAmount());
        Bill savedPaidB = billMapper.selectById(paidB.getId());
        assertEquals("PAID", savedPaidB.getStatus());
        assertEquals(36000, savedPaidB.getTotalAmount());
        Bill savedUnpaidC = billMapper.selectById(unpaidC.getId());
        assertEquals("UNPAID", savedUnpaidC.getStatus());
        assertEquals(20000, savedUnpaidC.getTotalAmount());
        assertNull(savedUnpaidC.getPaidDate());

        BillItem savedItemA = billItemMapper.selectById(itemA.getId());
        assertEquals(3, savedItemA.getLessonCount());
        assertEquals(20000, savedItemA.getUnitPrice());
        assertEquals(60000, savedItemA.getSubtotal());
        BillItem savedItemB = billItemMapper.selectById(itemB.getId());
        assertEquals(2, savedItemB.getLessonCount());
        assertEquals(18000, savedItemB.getUnitPrice());
        assertEquals(36000, savedItemB.getSubtotal());
        BillItem savedItemC = billItemMapper.selectById(itemC.getId());
        assertEquals(1, savedItemC.getLessonCount());
        assertEquals(20000, savedItemC.getSubtotal());

        // 退费单与明细金额快照
        Refund refundA = refundOfBill(paidA.getId());
        assertNotNull(refundA);
        assertEquals("PENDING_REFUND", refundA.getStatus());
        assertEquals(20000, refundA.getTotalAmount());
        assertEquals("学生退课，结算未上 1 节", refundA.getRemark());
        assertNull(refundA.getRefundDate());
        List<RefundItem> itemsA = refundItemMapper.selectList(new LambdaQueryWrapper<RefundItem>()
                .eq(RefundItem::getRefundId, refundA.getId()));
        assertEquals(1, itemsA.size());
        assertEquals(chineseId, itemsA.get(0).getSubjectId());
        assertEquals(1, itemsA.get(0).getLessonCount());
        assertEquals(20000, itemsA.get(0).getUnitPrice());
        assertEquals(20000, itemsA.get(0).getSubtotal());

        Refund refundB = refundOfBill(paidB.getId());
        assertNotNull(refundB);
        assertEquals(18000, refundB.getTotalAmount());
        List<RefundItem> itemsB = refundItemMapper.selectList(new LambdaQueryWrapper<RefundItem>()
                .eq(RefundItem::getRefundId, refundB.getId()));
        assertEquals(1, itemsB.size());
        assertEquals(18000, itemsB.get(0).getUnitPrice(), "退费明细沿用原收费单快照单价");
        assertEquals(18000, itemsB.get(0).getSubtotal());

        // PARTIAL 的待入账折价转未挂账退款
        List<RefundPending> pendings = refundPendingMapper.selectList(new LambdaQueryWrapper<RefundPending>()
                .eq(RefundPending::getStudentId, studentId));
        assertEquals(1, pendings.size());
        RefundPending pending = pendings.get(0);
        assertEquals(5000, pending.getAmount());
        assertEquals(partialA.getId(), pending.getSourceLessonId());
        assertEquals(a, pending.getSourceMonth());
        assertEquals("PENDING", pending.getStatus());
        assertEquals(ids(settlement.get("refundPendingIds")).get(0).longValue(), pending.getId().longValue());

        // 全部活课次作废；PARTIAL 折价状态转未挂账
        for (Lesson lesson : List.of(taughtA, partialA, pendingA, taughtB, pendingB, taughtC, pendingC)) {
            assertEquals("CANCELLED", lessonMapper.selectById(lesson.getId()).getStatus());
        }
        assertEquals("UNBILLED_REFUND", lessonMapper.selectById(partialA.getId()).getDeductionState());

        // 主记录与汇总
        OperationLog mainLog = singleStudentLog(studentId, "STUDENT_WITHDRAW");
        assertEquals("跨月退课备注", mainLog.getRemark());
        JsonNode extra = objectMapper.readTree(mainLog.getExtra());
        assertEquals(2, extra.get("refundCount").asInt());
        assertEquals(7, extra.get("voidedLessonCount").asInt());
        assertEquals(0, extra.get("offlineCollectCount").asInt());
        assertEquals(1, extra.get("refundPendingCount").asInt());
    }

    // ------------------------------------------------------------------ PAID 已全部上完

    @Test
    void withdrawFullyTaughtPaidBillProducesNoRefundAndKeepsBillUnchanged() throws Exception {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "已上完退课", "ACTIVE", chineseId, 20000);
        long studentId = student.getId();
        long courseId = courseOf(studentId, chineseId).getId();
        String month = MonthUtil.format(DateTimeUtil.currentMonth());

        Bill paid = createBill(TEACHER_A, studentId, month, 40000, "PAID");
        BillItem item = createBillItem(paid.getId(), chineseId, "NORMAL", month, 2, 20000);
        Lesson completed1 = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                DateTimeUtil.today().withDayOfMonth(1), month, paid.getId());
        Lesson completed2 = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                DateTimeUtil.today().withDayOfMonth(2), month, paid.getId());

        JsonNode data = dataOf(postAction(TEACHER_A, studentId, "withdraw", Map.of()));

        assertEquals("WITHDRAWN", data.get("toStatus").asText());
        assertEquals(2, data.get("affectedLessonCount").asInt());
        JsonNode settlement = data.get("settlement");
        assertEquals(0, settlement.get("refunds").size(), "未上 0 节不生成退费单");
        assertEquals(0, settlement.get("cancelledBillIds").size());
        assertEquals(0, settlement.get("recalculatedBills").size());
        assertEquals(2, settlement.get("voidedLessonCount").asInt());
        assertEquals(0, settlement.get("offlineCollectLessons").size());
        assertEquals(0, settlement.get("refundPendingIds").size());

        assertEquals(0L, refundMapper.selectCount(new LambdaQueryWrapper<Refund>()
                .eq(Refund::getTeacherId, TEACHER_A)));
        assertEquals(0L, refundPendingMapper.selectCount(new LambdaQueryWrapper<RefundPending>()
                .eq(RefundPending::getTeacherId, TEACHER_A)));

        Bill saved = billMapper.selectById(paid.getId());
        assertEquals("PAID", saved.getStatus(), "已收账单不因退课改状态");
        assertEquals(40000, saved.getTotalAmount());
        BillItem savedItem = billItemMapper.selectById(item.getId());
        assertEquals(2, savedItem.getLessonCount());
        assertEquals(40000, savedItem.getSubtotal());

        assertEquals("CANCELLED", lessonMapper.selectById(completed1.getId()).getStatus());
        assertEquals("CANCELLED", lessonMapper.selectById(completed2.getId()).getStatus());

        OperationLog mainLog = singleStudentLog(studentId, "STUDENT_WITHDRAW");
        assertEquals("退课结算：生成退费单 0 张；线下收取课次 0 节", mainLog.getRemark());
        assertEquals(0, objectMapper.readTree(mainLog.getExtra()).get("refundCount").asInt());
    }

    // ------------------------------------------------------------------ PAUSED 学生退课

    @Test
    void withdrawFromPausedStudentStillSettlesPaidBill() throws Exception {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "暂停退课有账单", "PAUSED", chineseId, 20000);
        long studentId = student.getId();
        long courseId = courseOf(studentId, chineseId).getId();
        String month = MonthUtil.format(DateTimeUtil.currentMonth());

        Bill paid = createBill(TEACHER_A, studentId, month, 40000, "PAID");
        createBillItem(paid.getId(), chineseId, "NORMAL", month, 2, 20000);
        Lesson taught = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                DateTimeUtil.today().withDayOfMonth(1), month, paid.getId());
        Lesson pending = insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                DateTimeUtil.today().withDayOfMonth(2), month, paid.getId());

        JsonNode data = dataOf(postAction(TEACHER_A, studentId, "withdraw",
                Map.of("remark", "暂停后退课")));

        assertEquals("PAUSED", data.get("fromStatus").asText());
        assertEquals("暂停", data.get("fromStatusLabel").asText());
        assertEquals("WITHDRAWN", data.get("toStatus").asText());
        JsonNode settlement = data.get("settlement");
        assertEquals(1, settlement.get("refunds").size());
        assertEquals(20000, settlement.get("refunds").get(0).get("totalAmount").asInt());
        assertEquals(2, settlement.get("voidedLessonCount").asInt());

        assertEquals("WITHDRAWN", studentMapper.selectById(studentId).getStatus());
        assertEquals("CLOSED", courseMapper.selectById(courseId).getStatus());
        assertEquals("CANCELLED", lessonMapper.selectById(taught.getId()).getStatus());
        assertEquals("CANCELLED", lessonMapper.selectById(pending.getId()).getStatus());

        Refund refund = refundOfBill(paid.getId());
        assertNotNull(refund);
        assertEquals(20000, refund.getTotalAmount());
        assertEquals("学生退课，结算未上 1 节", refund.getRemark());
        assertEquals("PAID", billMapper.selectById(paid.getId()).getStatus());

        OperationLog mainLog = singleStudentLog(studentId, "STUDENT_WITHDRAW");
        assertEquals("PAUSED", mainLog.getFromStatus());
        assertEquals("WITHDRAWN", mainLog.getToStatus());
        assertEquals("暂停后退课", mainLog.getRemark());
    }

    // ------------------------------------------------------------------ 辅助

    private Refund refundOfBill(long billId) {
        return refundMapper.selectOne(new LambdaQueryWrapper<Refund>()
                .eq(Refund::getBillId, billId)
                .last("LIMIT 1"));
    }

    private List<Long> ids(JsonNode array) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode node : array) {
            ids.add(node.asLong());
        }
        return ids;
    }
}
