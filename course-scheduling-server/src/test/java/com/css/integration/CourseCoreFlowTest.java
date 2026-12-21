package com.css.integration;

import com.css.auth.entity.Teacher;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.slot.entity.Slot;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task 8.1 完整业务闭环集成测试（真实 HTTP API 驱动）：
 * 建学生 → 排课保存生成当月收费单 → 标记已收 → 完成一节 + 部分上课一节 →
 * 次月保存触发少上折价扣减 → 次月账单标记已收 → 退课结算生成退费单 → 标记已退。
 *
 * <p>日期一律使用 {@link DateTimeUtil#today()} 动态推导；本类保存的当月课次都在「今天」，
 * 因此不依赖具体月内日期。</p>
 */
@Transactional
class CourseCoreFlowTest extends IntegrationTestSupport {

    @Test
    void fullBusinessFlowEnrollmentToWithdrawAndRefund() throws Exception {
        LocalDate today = DateTimeUtil.today();
        YearMonth current = YearMonth.from(today);
        YearMonth next = current.plusMonths(1);
        String currentMonth = MonthUtil.format(current);
        String nextMonth = MonthUtil.format(next);
        int unitPrice = 20000;

        Teacher teacher = createTeacher("闭环老师");
        long teacherId = teacher.getId();
        Subject chinese = chineseSubject();
        // 两个端点相邻时段：同一学生同日多节课不重叠
        Slot morning = createSlot(teacherId, "上午", LocalTime.of(9, 0), LocalTime.of(11, 0), 1);
        Slot noon = createSlot(teacherId, "午间", LocalTime.of(11, 0), LocalTime.of(13, 0), 2);

        // ---------------------------------------------------------------- 1. 建学生（含语文收费）
        JsonNode student = createStudentViaApi(teacherId, "闭环学生", chinese.getId(), unitPrice);
        long studentId = student.path("id").asLong();
        long courseId = student.path("courses").get(0).path("id").asLong();
        assertEquals("ACTIVE", student.path("status").asText(), "建档后学生初始状态应为在读");
        assertEquals(1, student.path("courses").size());
        assertEquals(chinese.getId(), student.path("courses").get(0).path("subjectId").asLong());
        assertEquals(1, student.path("prices").size());
        assertEquals(unitPrice, student.path("prices").get(0).path("unitPrice").asInt());

        // ---------------------------------------------------------------- 2. 当月保存两节今日课 → 生成当月收费单
        JsonNode savedCurrent = dataOk(save(teacherId, chinese.getId(), currentMonth,
                List.of(addChange("c1", studentId, today, morning.getId()),
                        addChange("c2", studentId, today, noon.getId()))));
        assertEquals(2, savedCurrent.path("saved").size(), "两节课应保存成功");
        assertEquals(0, savedCurrent.path("conflicts").size());
        long completeLessonId = savedCurrent.path("saved").get(0).path("lessonId").asLong();
        long partialLessonId = savedCurrent.path("saved").get(1).path("lessonId").asLong();

        JsonNode currentBillEntries = savedCurrent.path("bills");
        assertEquals(1, currentBillEntries.size(), "应为该生生成一张当月收费单");
        JsonNode currentBillEntry = currentBillEntries.get(0);
        long currentBillId = currentBillEntry.path("billId").asLong();
        assertEquals("CREATED", currentBillEntry.path("action").asText());
        assertEquals(currentMonth, currentBillEntry.path("month").asText());
        assertEquals("UNPAID", currentBillEntry.path("status").asText());
        assertEquals(unitPrice * 2, currentBillEntry.path("totalAmount").asInt(),
                "当月收费单 = 2 节 × 200 元");

        JsonNode currentBill = dataOk(getReq(teacherId, "/api/bills/" + currentBillId));
        assertEquals(unitPrice * 2, currentBill.path("totalAmount").asInt());
        assertEquals(1, currentBill.path("items").size());
        JsonNode currentNormal = currentBill.path("items").get(0);
        assertEquals("NORMAL", currentNormal.path("itemType").asText());
        assertEquals(currentMonth, currentNormal.path("sourceMonth").asText());
        assertEquals(2, currentNormal.path("lessonCount").asInt());
        assertEquals(unitPrice, currentNormal.path("unitPrice").asInt());
        assertEquals(unitPrice * 2, currentNormal.path("subtotal").asInt());
        assertEquals(0, currentBill.path("deductions").size());
        assertEquals(currentBillId, reload(completeLessonId).getBillId(), "保存后课次应回写收费单归属");
        assertEquals(currentBillId, reload(partialLessonId).getBillId());

        // ---------------------------------------------------------------- 3. 标记已收
        JsonNode paidCurrent = postOk(teacherId, "/api/bills/" + currentBillId + "/mark-paid",
                map("paidDate", today.toString(), "remark", "闭环收款"));
        assertEquals("PAID", paidCurrent.path("status").asText());
        assertEquals(today.toString(), paidCurrent.path("paidDate").asText());
        assertEquals("BILL_MARK_PAID", paidCurrent.path("operationLogs").get(0).path("action").asText());

        // ---------------------------------------------------------------- 4. 完成一节 + 部分上课一节
        JsonNode completed = postOk(teacherId, "/api/lessons/" + completeLessonId + "/complete",
                map("remark", "完成"));
        assertEquals("COMPLETED", completed.path("lesson").path("status").asText());
        assertEquals(120, completed.path("lesson").path("actualMinutes").asInt());
        assertEquals(0, completed.path("lesson").path("shortMinutes").asInt());
        assertEquals(0, completed.path("lesson").path("deductionAmount").asInt());
        assertTrue(completed.path("lesson").path("deductionState").isNull(),
                "完成不产生少上折价");

        // 计划 120 分钟、实上 30 分钟、单价快照 200 元 → 少上 90 分钟、折价 150 元
        JsonNode partial = postOk(teacherId, "/api/lessons/" + partialLessonId + "/partial",
                map("actualMinutes", 30, "remark", "部分上课"));
        assertEquals("PARTIAL", partial.path("lesson").path("status").asText());
        assertEquals(30, partial.path("lesson").path("actualMinutes").asInt());
        assertEquals(90, partial.path("lesson").path("shortMinutes").asInt());
        assertEquals(15000, partial.path("lesson").path("deductionAmount").asInt());
        assertEquals("PENDING", partial.path("lesson").path("deductionState").asText());
        assertEquals(120, partial.path("lesson").path("plannedMinutes").asInt());

        Lesson partialDb = reload(partialLessonId);
        assertEquals("PARTIAL", partialDb.getStatus());
        assertEquals(30, partialDb.getActualMinutes());
        assertEquals(90, partialDb.getShortMinutes());
        assertEquals(15000, partialDb.getDeductionAmount());
        assertEquals("PENDING", partialDb.getDeductionState());

        // ---------------------------------------------------------------- 5. 次月保存一节 → 生成次月账单并扣减上月折价
        LocalDate nextLessonDate = next.atDay(10);
        JsonNode savedNext = dataOk(save(teacherId, chinese.getId(), nextMonth,
                List.of(addChange("c3", studentId, nextLessonDate, morning.getId()))));
        assertEquals(1, savedNext.path("saved").size());
        assertEquals(0, savedNext.path("conflicts").size());
        long nextLessonId = savedNext.path("saved").get(0).path("lessonId").asLong();

        JsonNode nextBillEntries = savedNext.path("bills");
        assertEquals(1, nextBillEntries.size(), "应为该生生成次月收费单");
        JsonNode nextBillEntry = nextBillEntries.get(0);
        long nextBillId = nextBillEntry.path("billId").asLong();
        assertEquals("CREATED", nextBillEntry.path("action").asText());
        assertEquals(nextMonth, nextBillEntry.path("month").asText());
        assertEquals("UNPAID", nextBillEntry.path("status").asText());
        assertEquals(unitPrice - 15000, nextBillEntry.path("totalAmount").asInt(),
                "次月账单 = 1 节 × 200 元 − 上月少上折价 150 元");

        JsonNode nextBill = dataOk(getReq(teacherId, "/api/bills/" + nextBillId));
        assertEquals(unitPrice - 15000, nextBill.path("totalAmount").asInt());
        assertTrue(nextBill.path("totalAmount").asInt() >= 0, "扣减后总额不得为负");
        assertEquals(15000, nextBill.path("deductionTotal").asInt());
        assertEquals(1, nextBill.path("items").size());
        JsonNode nextNormal = nextBill.path("items").get(0);
        assertEquals("NORMAL", nextNormal.path("itemType").asText());
        assertEquals(nextMonth, nextNormal.path("sourceMonth").asText());
        assertEquals(1, nextNormal.path("lessonCount").asInt());
        assertEquals(unitPrice, nextNormal.path("unitPrice").asInt());
        assertEquals(unitPrice, nextNormal.path("subtotal").asInt());

        JsonNode deductions = nextBill.path("deductions");
        assertEquals(1, deductions.size(), "次月账单应含 1 条上月少上折价负向明细");
        JsonNode deduction = deductions.get(0);
        assertEquals(partialLessonId, deduction.path("lessonId").asLong());
        assertEquals(currentMonth, deduction.path("sourceMonth").asText());
        assertEquals(90, deduction.path("shortMinutes").asInt());
        assertEquals(120, deduction.path("plannedMinutes").asInt());
        assertEquals(15000, deduction.path("deductionAmount").asInt());
        assertEquals("BILLED", reload(partialLessonId).getDeductionState(),
                "折价入账后应标记为已入账，避免重复扣减");
        assertEquals(nextBillId, reload(nextLessonId).getBillId());

        // ---------------------------------------------------------------- 6. 次月账单标记已收
        JsonNode paidNext = postOk(teacherId, "/api/bills/" + nextBillId + "/mark-paid",
                map("paidDate", today.toString(), "remark", "次月预收"));
        assertEquals("PAID", paidNext.path("status").asText());

        // ---------------------------------------------------------------- 7. 退课结算 → 退费单
        JsonNode withdraw = postOk(teacherId, "/api/students/" + studentId + "/withdraw",
                map("remark", "闭环退课"));
        assertEquals(studentId, withdraw.path("studentId").asLong());
        assertEquals("ACTIVE", withdraw.path("fromStatus").asText());
        assertEquals("WITHDRAWN", withdraw.path("toStatus").asText());
        assertEquals(3, withdraw.path("affectedLessonCount").asInt());

        JsonNode settlement = withdraw.path("settlement");
        assertFalse(settlement.isNull());
        assertEquals(0, settlement.path("cancelledBillIds").size());
        assertEquals(0, settlement.path("recalculatedBills").size());
        assertEquals(3, settlement.path("voidedLessonCount").asInt());
        assertEquals(0, settlement.path("offlineCollectLessons").size());
        assertEquals(0, settlement.path("refundPendingIds").size());

        JsonNode refundBriefs = settlement.path("refunds");
        assertEquals(1, refundBriefs.size(), "已收的次月账单含 1 节未上，应生成 1 张退费单");
        JsonNode refundBrief = refundBriefs.get(0);
        long refundId = refundBrief.path("refundId").asLong();
        assertEquals(nextBillId, refundBrief.path("billId").asLong());
        assertEquals(nextMonth, refundBrief.path("billMonth").asText());
        // D9：已收账单退费 = 未上节数 × 明细单价快照（1 节 × 200 元）
        assertEquals(unitPrice, refundBrief.path("totalAmount").asInt());

        JsonNode refund = dataOk(getReq(teacherId, "/api/refunds/" + refundId));
        assertEquals("PENDING_REFUND", refund.path("status").asText());
        assertEquals(nextBillId, refund.path("billId").asLong());
        assertEquals(nextMonth, refund.path("billMonth").asText());
        assertEquals(unitPrice, refund.path("totalAmount").asInt());
        assertTrue(refund.path("refundDate").isNull(), "退费单生成时为待退，尚无到账日期");
        assertEquals(1, refund.path("items").size());
        assertEquals(1, refund.path("items").get(0).path("lessonCount").asInt());
        assertEquals(unitPrice, refund.path("items").get(0).path("unitPrice").asInt());
        assertEquals(unitPrice, refund.path("items").get(0).path("subtotal").asInt());
        assertEquals("REFUND_GENERATE", refund.path("operationLogs").get(0).path("action").asText());

        // 学生 / 课程 / 活课次状态
        JsonNode studentAfter = dataOk(getReq(teacherId, "/api/students/" + studentId));
        assertEquals("WITHDRAWN", studentAfter.path("status").asText());
        assertEquals(courseId, studentAfter.path("courses").get(0).path("id").asLong());
        assertEquals("CLOSED", studentAfter.path("courses").get(0).path("status").asText());
        assertEquals(0, studentAfter.path("summary").path("liveLessonCount").asInt(),
                "退课应作废全部活课次");
        for (long lessonId : List.of(completeLessonId, partialLessonId, nextLessonId)) {
            assertEquals("CANCELLED", reload(lessonId).getStatus());
        }

        // 原已收收费单金额/状态不因退课改变
        assertEquals("PAID", billMapper.selectById(currentBillId).getStatus());
        assertEquals(unitPrice * 2, billMapper.selectById(currentBillId).getTotalAmount());
        assertEquals("PAID", billMapper.selectById(nextBillId).getStatus());
        assertEquals(unitPrice - 15000, billMapper.selectById(nextBillId).getTotalAmount());

        // ---------------------------------------------------------------- 8. 标记已退
        JsonNode refunded = postOk(teacherId, "/api/refunds/" + refundId + "/mark-refunded",
                map("refundDate", today.toString(), "remark", "闭环退款"));
        assertEquals("REFUNDED", refunded.path("status").asText());
        assertEquals(today.toString(), refunded.path("refundDate").asText());
        assertEquals("REFUND_MARK_REFUNDED", refunded.path("operationLogs").get(0).path("action").asText());

        // 完整闭环后原收费单金额仍未因退费被改写（spec：原收费单金额 SHALL NOT 被修改）
        assertEquals("PAID", billMapper.selectById(nextBillId).getStatus());
        assertEquals(unitPrice - 15000, billMapper.selectById(nextBillId).getTotalAmount());
    }
}
