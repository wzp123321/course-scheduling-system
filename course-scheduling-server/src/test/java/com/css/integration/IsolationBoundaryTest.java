package com.css.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.auth.entity.Teacher;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.lesson.entity.Lesson;
import com.css.slot.entity.Slot;
import com.css.subject.entity.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task 8.2 隔离与边界回归集成测试：
 * 跨教师访问全部对象按不存在（40401）；收费单生成后取消被拒；已收账单后加课进入下张账单往月补计；
 * 同学生同日跨学科时间重叠被拦、端点相邻放行；排课 save 中引用跨教师 lessonId 按 LESSON_NOT_FOUND。
 */
@Transactional
class IsolationBoundaryTest extends IntegrationTestSupport {

    private Teacher teacherA;
    private Teacher teacherB;
    private Subject chinese;
    private long chineseId;
    private Slot slotA;
    private LocalDate today;
    private YearMonth current;
    private YearMonth next;
    private String currentMonth;
    private String nextMonth;

    @BeforeEach
    void setUp() {
        teacherA = createTeacher("隔离A老师");
        teacherB = createTeacher("隔离B老师");
        chinese = chineseSubject();
        chineseId = chinese.getId();
        slotA = createSlot(teacherA.getId(), "上午", LocalTime.of(9, 0), LocalTime.of(11, 0), 1);
        today = DateTimeUtil.today();
        current = YearMonth.from(today);
        next = current.plusMonths(1);
        currentMonth = MonthUtil.format(current);
        nextMonth = MonthUtil.format(next);
    }

    // ================================================================== 跨教师访问全部对象

    @Test
    void crossTeacherAccessToStudentsSlotsLessonsBillsAndRefundsReturnsNotFound() throws Exception {
        long teacherAId = teacherA.getId();
        long teacherBId = teacherB.getId();

        JsonNode student = createStudentViaApi(teacherAId, "隔离学生", chineseId, 20000);
        long studentId = student.path("id").asLong();
        JsonNode saved = dataOk(save(teacherAId, chineseId, currentMonth,
                List.of(addChange("c1", studentId, today, slotA.getId()))));
        long lessonId = saved.path("saved").get(0).path("lessonId").asLong();
        long billId = saved.path("bills").get(0).path("billId").asLong();
        assertEquals("CREATED", saved.path("bills").get(0).path("action").asText());

        Map<String, Object> profile = map(
                "name", "越权改名", "gender", "MALE", "gradeCode", "SENIOR_1", "address", "",
                "parentName", "", "parentPhone", "13800138000", "school", "", "remark", "");
        Map<String, Object> reopen = map("prices", List.of(map("subjectId", chineseId, "unitPrice", 20000)));

        // ---- 学生对象
        assertNotFound(teacherBId, "GET", "/api/students/" + studentId, null);
        assertNotFound(teacherBId, "GET", "/api/students/" + studentId + "/operation-logs", null);
        assertNotFound(teacherBId, "PUT", "/api/students/" + studentId + "/update", profile);
        assertNotFound(teacherBId, "PUT", "/api/students/" + studentId + "/prices/" + chineseId,
                map("unitPrice", 25000));
        for (String action : List.of("close", "pause", "resume", "withdraw")) {
            assertNotFound(teacherBId, "POST", "/api/students/" + studentId + "/" + action, map("remark", "越权"));
        }
        assertNotFound(teacherBId, "POST", "/api/students/" + studentId + "/reopen", reopen);

        // ---- 时段模板对象（B 的列表也不得包含 A 的时段）
        assertNotFound(teacherBId, "PUT", "/api/slots/" + slotA.getId(),
                map("name", "越权", "startTime", "09:00", "endTime", "10:00"));
        assertNotFound(teacherBId, "DELETE", "/api/slots/" + slotA.getId() + "/delete", null);
        assertEquals(0, dataOk(getReq(teacherBId, "/api/slots")).size());

        // ---- 课次对象及全部操作端点
        assertNotFound(teacherBId, "GET", "/api/lessons/" + lessonId, null);
        assertNotFound(teacherBId, "POST", "/api/lessons/" + lessonId + "/complete", map());
        assertNotFound(teacherBId, "POST", "/api/lessons/" + lessonId + "/partial", map("actualMinutes", 30));
        assertNotFound(teacherBId, "POST", "/api/lessons/" + lessonId + "/leave", map());
        assertNotFound(teacherBId, "POST", "/api/lessons/" + lessonId + "/correct", map("targetStatus", "LEAVE"));
        assertNotFound(teacherBId, "POST", "/api/lessons/" + lessonId + "/note", map("content", "越权"));
        assertNotFound(teacherBId, "PUT", "/api/lessons/" + lessonId + "/note/update", map("content", "越权"));

        // ---- 收费单对象（A 尚未收款）
        assertNotFound(teacherBId, "GET", "/api/bills/" + billId, null);
        assertNotFound(teacherBId, "POST", "/api/bills/" + billId + "/mark-paid",
                map("paidDate", today.toString()));
        assertNotFound(teacherBId, "POST", "/api/bills/" + billId + "/revoke-paid", map());

        // A 标记已收后，B 再撤销仍按不存在处理
        JsonNode paid = postOk(teacherAId, "/api/bills/" + billId + "/mark-paid",
                map("paidDate", today.toString(), "remark", "A 收款"));
        assertEquals("PAID", paid.path("status").asText());
        assertNotFound(teacherBId, "POST", "/api/bills/" + billId + "/revoke-paid", map());

        // A 退课生成退费单
        JsonNode withdraw = postOk(teacherAId, "/api/students/" + studentId + "/withdraw",
                map("remark", "A 退课"));
        JsonNode settlement = withdraw.path("settlement");
        assertEquals(1, settlement.path("refunds").size());
        long refundId = settlement.path("refunds").get(0).path("refundId").asLong();

        assertNotFound(teacherBId, "GET", "/api/refunds/" + refundId, null);
        assertNotFound(teacherBId, "POST", "/api/refunds/" + refundId + "/mark-refunded",
                map("refundDate", today.toString()));

        // ---- 列表范围隔离：B 查 A 的对象自然为空，A 自己可见
        assertEquals(0, dataOk(getReq(teacherBId, "/api/students")).path("total").asInt());
        assertEquals(0, dataOk(getReq(teacherBId, "/api/lessons", "studentId", String.valueOf(studentId)))
                .path("total").asInt());
        assertEquals(0, dataOk(getReq(teacherBId, "/api/bills", "studentId", String.valueOf(studentId)))
                .path("total").asInt());
        assertEquals(0, dataOk(getReq(teacherBId, "/api/refunds", "studentId", String.valueOf(studentId)))
                .path("total").asInt());
        assertEquals(1, dataOk(getReq(teacherAId, "/api/bills", "studentId", String.valueOf(studentId)))
                .path("total").asInt());
    }

    @Test
    void crossTeacherRefundPendingAndOperationLogsAreScoped() throws Exception {
        long teacherAId = teacherA.getId();
        long teacherBId = teacherB.getId();

        // 二名学生：保存本月一节 → 部分上课产生折价 → 退课把未入账折价转未挂账退款
        JsonNode student = createStudentViaApi(teacherAId, "折价待退学生", chineseId, 20000);
        long studentId = student.path("id").asLong();
        JsonNode saved = dataOk(save(teacherAId, chineseId, currentMonth,
                List.of(addChange("c1", studentId, today, slotA.getId()))));
        long lessonId = saved.path("saved").get(0).path("lessonId").asLong();
        JsonNode partial = postOk(teacherAId, "/api/lessons/" + lessonId + "/partial",
                map("actualMinutes", 30));
        assertEquals(15000, partial.path("lesson").path("deductionAmount").asInt());

        JsonNode withdraw = postOk(teacherAId, "/api/students/" + studentId + "/withdraw", map("remark", "退课"));
        JsonNode settlement = withdraw.path("settlement");
        assertEquals(0, settlement.path("refunds").size(), "未收账单不应生成退费单");
        assertEquals(1, settlement.path("refundPendingIds").size(), "未入账折价应转未挂账退款");
        long refundPendingId = settlement.path("refundPendingIds").get(0).asLong();

        // B 不能处理 A 的未挂账退款，列表也不可见
        assertNotFound(teacherBId, "POST", "/api/refund-pendings/" + refundPendingId + "/transfer",
                map("remark", "越权转账"));
        assertEquals(0, dataOk(getReq(teacherBId, "/api/refund-pendings",
                "studentId", String.valueOf(studentId))).path("total").asInt());

        JsonNode pendingPage = dataOk(getReq(teacherAId, "/api/refund-pendings",
                "studentId", String.valueOf(studentId)));
        assertEquals(1, pendingPage.path("total").asInt());
        assertEquals(refundPendingId, pendingPage.path("list").get(0).path("id").asLong());

        // 学生操作记录端点同样按归属校验；A 自己的记录含退课留痕
        assertNotFound(teacherBId, "GET", "/api/students/" + studentId + "/operation-logs", null);
        JsonNode logs = dataOk(getReq(teacherAId, "/api/students/" + studentId + "/operation-logs",
                "size", "100"));
        boolean withdrawLogged = false;
        for (JsonNode log : logs.path("list")) {
            if ("STUDENT_WITHDRAW".equals(log.path("action").asText())) {
                withdrawLogged = true;
            }
        }
        assertTrue(withdrawLogged, "学生操作记录应包含 STUDENT_WITHDRAW 留痕");
    }

    // ================================================================== 收费单生成后取消课次被拒

    @Test
    void billedLessonCannotBeRemovedAfterBillGenerated() throws Exception {
        long teacherAId = teacherA.getId();
        LocalDate date = next.atDay(10);

        JsonNode student = createStudentViaApi(teacherAId, "已计费取消学生", chineseId, 20000);
        long studentId = student.path("id").asLong();
        JsonNode saved = dataOk(save(teacherAId, chineseId, nextMonth,
                List.of(addChange("c1", studentId, date, slotA.getId()))));
        long lessonId = saved.path("saved").get(0).path("lessonId").asLong();
        long billId = saved.path("bills").get(0).path("billId").asLong();
        assertEquals(billId, reload(lessonId).getBillId(), "保存后课次已计入收费单");

        JsonNode removed = dataOk(save(teacherAId, chineseId, nextMonth,
                List.of(removeChange("c1", lessonId))));
        assertEquals(0, removed.path("saved").size());
        JsonNode conflicts = removed.path("conflicts");
        assertEquals(1, conflicts.size());
        JsonNode conflict = conflicts.get(0);
        assertEquals("REMOVE", conflict.path("type").asText());
        assertEquals("BILLED_CANNOT_REMOVE", conflict.path("reason").asText());
        assertEquals("已计费课次不可取消，请改调课或顺延", conflict.path("reasonLabel").asText());
        assertEquals(lessonId, conflict.path("lessonId").asLong());

        Lesson unchanged = reload(lessonId);
        assertEquals("PENDING", unchanged.getStatus(), "已计费课次不得被取消");
        assertEquals(billId, unchanged.getBillId());
        assertEquals("UNPAID", billMapper.selectById(billId).getStatus());
        assertEquals(20000, billMapper.selectById(billId).getTotalAmount());
    }

    // ================================================================== 已收账单后加课 → 下张账单往月补计

    @Test
    void addingLessonAfterPaidBillGoesToNextBillAsPriorMonth() throws Exception {
        long teacherAId = teacherA.getId();
        Slot noon = createSlot(teacherAId, "午间", LocalTime.of(11, 0), LocalTime.of(13, 0), 2);

        JsonNode student = createStudentViaApi(teacherAId, "已收加课学生", chineseId, 20000);
        long studentId = student.path("id").asLong();

        // 本月保存第一节课并标记已收
        JsonNode first = dataOk(save(teacherAId, chineseId, currentMonth,
                List.of(addChange("c1", studentId, today, slotA.getId()))));
        long firstLessonId = first.path("saved").get(0).path("lessonId").asLong();
        long paidBillId = first.path("bills").get(0).path("billId").asLong();
        JsonNode paid = postOk(teacherAId, "/api/bills/" + paidBillId + "/mark-paid",
                map("paidDate", today.toString()));
        assertEquals("PAID", paid.path("status").asText());
        assertEquals(20000, paid.path("totalAmount").asInt());

        // 已收账单月份继续加课：成功保存，但新加课次不并入已收账单
        JsonNode added = dataOk(save(teacherAId, chineseId, currentMonth,
                List.of(addChange("c2", studentId, today, noon.getId()))));
        assertEquals(1, added.path("saved").size(), "已收账单月份仍允许加课");
        assertEquals(0, added.path("conflicts").size());
        long addedLessonId = added.path("saved").get(0).path("lessonId").asLong();

        JsonNode skipped = added.path("bills").get(0);
        assertEquals("SKIPPED_PAID", skipped.path("action").asText());
        assertEquals(paidBillId, skipped.path("billId").asLong());
        assertEquals("PAID", skipped.path("status").asText());
        assertEquals(20000, skipped.path("totalAmount").asInt(), "已收账单金额不变");
        assertNull(reload(addedLessonId).getBillId(), "新加课次保持未计费，等待下张账单");

        JsonNode paidBill = dataOk(getReq(teacherAId, "/api/bills/" + paidBillId));
        assertEquals(1, paidBill.path("items").size());
        assertEquals(1, paidBill.path("items").get(0).path("lessonCount").asInt());
        assertEquals(20000, paidBill.path("totalAmount").asInt());

        // 次月保存一节 → 生成下张账单：当月课 + 往月补计课
        JsonNode nextSaved = dataOk(save(teacherAId, chineseId, nextMonth,
                List.of(addChange("c3", studentId, next.atDay(10), slotA.getId()))));
        long nextLessonId = nextSaved.path("saved").get(0).path("lessonId").asLong();
        JsonNode nextBillEntry = nextSaved.path("bills").get(0);
        long nextBillId = nextBillEntry.path("billId").asLong();
        assertEquals("CREATED", nextBillEntry.path("action").asText());
        assertEquals(40000, nextBillEntry.path("totalAmount").asInt(),
                "下张账单 = 本月未计费 1 节 + 次月 1 节，均为 200 元");

        JsonNode nextBill = dataOk(getReq(teacherAId, "/api/bills/" + nextBillId));
        assertEquals(2, nextBill.path("items").size());
        boolean normalSeen = false;
        boolean priorSeen = false;
        for (JsonNode item : nextBill.path("items")) {
            String type = item.path("itemType").asText();
            if ("NORMAL".equals(type)) {
                normalSeen = true;
                assertEquals(nextMonth, item.path("sourceMonth").asText());
                assertEquals(1, item.path("lessonCount").asInt());
                assertEquals(20000, item.path("unitPrice").asInt());
                assertEquals(20000, item.path("subtotal").asInt());
            } else if ("PRIOR_MONTH".equals(type)) {
                priorSeen = true;
                assertEquals(currentMonth, item.path("sourceMonth").asText(),
                        "往月补计明细应标明来源月份");
                assertEquals(1, item.path("lessonCount").asInt());
                assertEquals(20000, item.path("unitPrice").asInt());
                assertEquals(20000, item.path("subtotal").asInt());
            }
        }
        assertTrue(normalSeen, "下张账单应包含次月当月明细");
        assertTrue(priorSeen, "下张账单应包含已收月份新增课次的往月补计明细");
        assertEquals(nextBillId, reload(addedLessonId).getBillId(), "本月未计费课次应绑定到下张账单");
        assertEquals(nextBillId, reload(nextLessonId).getBillId());
        assertEquals(paidBillId, reload(firstLessonId).getBillId(), "原已计费课次仍归属原账单");

        // 已收原账单在生成下张账单后仍不变
        JsonNode paidBillAgain = dataOk(getReq(teacherAId, "/api/bills/" + paidBillId));
        assertEquals("PAID", paidBillAgain.path("status").asText());
        assertEquals(20000, paidBillAgain.path("totalAmount").asInt());
        assertEquals(1, paidBillAgain.path("items").get(0).path("lessonCount").asInt());
    }

    // ================================================================== 同学生同日跨学科时间重叠

    @Test
    void sameStudentSameDayCrossSubjectOverlapIsBlockedButAdjacentEndpointAllowed() throws Exception {
        long teacherAId = teacherA.getId();
        LocalDate date = next.atDay(12);
        Subject math = createSubject("数学", 2);
        // 09:00–11:00（slotA）与 10:00–12:00 重叠，与 11:00–13:00 端点相邻
        Slot overlapping = createSlot(teacherAId, "上午二", LocalTime.of(10, 0), LocalTime.of(12, 0), 2);
        Slot adjacent = createSlot(teacherAId, "午间", LocalTime.of(11, 0), LocalTime.of(13, 0), 3);

        JsonNode student = createStudentViaApi(teacherAId, "跨学科学生",
                Map.of(chineseId, 20000, math.getId(), 18000));
        long studentId = student.path("id").asLong();
        assertEquals(2, student.path("courses").size(), "学生应同时有语文、数学两门课程");

        // 同日已有数学课 09:00–11:00
        JsonNode mathSaved = dataOk(save(teacherAId, math.getId(), nextMonth,
                List.of(addChange("m1", studentId, date, slotA.getId()))));
        long mathLessonId = mathSaved.path("saved").get(0).path("lessonId").asLong();

        // 语文课：10:00–12:00 跨学科重叠被拦；11:00–13:00 端点相邻放行
        JsonNode chineseSaved = dataOk(save(teacherAId, chineseId, nextMonth, List.of(
                addChange("c1", studentId, date, overlapping.getId()),
                addChange("c2", studentId, date, adjacent.getId()))));
        assertEquals(1, chineseSaved.path("saved").size(), "仅端点相邻的语文课应保存");
        assertEquals("c2", chineseSaved.path("saved").get(0).path("clientId").asText());

        JsonNode conflicts = chineseSaved.path("conflicts");
        assertEquals(1, conflicts.size());
        JsonNode conflict = conflicts.get(0);
        assertEquals("c1", conflict.path("clientId").asText());
        assertEquals("TIME_OVERLAP", conflict.path("reason").asText());
        assertEquals("该学生同日已有时间重叠的课次", conflict.path("reasonLabel").asText());
        assertEquals(mathLessonId, conflict.path("occupant").path("lessonId").asLong());
        assertEquals(studentId, conflict.path("occupant").path("studentId").asLong());
        assertEquals("09:00", conflict.path("occupant").path("slotStart").asText());
        assertEquals("11:00", conflict.path("occupant").path("slotEnd").asText());

        List<Lesson> lessons = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherAId)
                .eq(Lesson::getStudentId, studentId)
                .eq(Lesson::getLessonDate, date));
        assertEquals(2, lessons.size(), "重叠语文课不得落库，仅数学课与相邻语文课存在");
        assertFalse(lessons.stream().anyMatch(l -> overlapping.getId().equals(l.getSlotId())),
                "重叠格不得生成课次");
        assertTrue(lessons.stream().anyMatch(l -> adjacent.getId().equals(l.getSlotId())));
        Lesson adjacentLesson = reload(chineseSaved.path("saved").get(0).path("lessonId").asLong());
        assertEquals("PENDING", adjacentLesson.getStatus());
        assertEquals(chineseId, courseMapper.selectById(adjacentLesson.getCourseId()).getSubjectId());
        assertEquals(mathLessonId, reload(mathLessonId).getId());
        assertEquals("PENDING", reload(mathLessonId).getStatus());
    }

    // ================================================================== 跨教师 lessonId 在排课 save 中按不存在

    @Test
    void crossTeacherLessonReferencesAreLessonNotFoundInScheduleSave() throws Exception {
        long teacherAId = teacherA.getId();
        long teacherBId = teacherB.getId();
        JsonNode student = createStudentViaApi(teacherAId, "A排课学生", chineseId, 20000);
        long studentId = student.path("id").asLong();
        long courseId = student.path("courses").get(0).path("id").asLong();

        // A 的下月两节课 + 一条顺延待排记录
        JsonNode saved = dataOk(save(teacherAId, chineseId, nextMonth, List.of(
                addChange("a1", studentId, next.atDay(5), slotA.getId()),
                addChange("a2", studentId, next.atDay(6), slotA.getId()))));
        long lesson1 = saved.path("saved").get(0).path("lessonId").asLong();
        long lesson2 = saved.path("saved").get(1).path("lessonId").asLong();
        long billId = saved.path("bills").get(0).path("billId").asLong();
        Lesson deferred = newLesson(teacherAId, studentId, courseId, null, null, "DEFERRED_PENDING",
                null, currentMonth);

        // B 用自己的 token 引用 A 的 lessonId / originLessonId
        Slot slotB = createSlot(teacherBId, "B上午", LocalTime.of(9, 0), LocalTime.of(11, 0), 1);
        JsonNode bSaved = dataOk(save(teacherBId, chineseId, nextMonth, List.of(
                removeChange("b1", lesson1),
                moveChange("b2", lesson2, next.atDay(7), slotB.getId()),
                deferMakeupChange("b3", deferred.getId(), next.atDay(8), slotB.getId()))));

        assertEquals(0, bSaved.path("saved").size(), "跨教师引用不得落库");
        JsonNode conflicts = bSaved.path("conflicts");
        assertEquals(3, conflicts.size());
        for (JsonNode conflict : conflicts) {
            assertEquals("LESSON_NOT_FOUND", conflict.path("reason").asText(),
                    "跨教师 lessonId 应按不存在语义返回 LESSON_NOT_FOUND: " + conflict);
        }

        // A 的课次、顺延记录、收费单均未被 B 的请求影响
        assertEquals("PENDING", reload(lesson1).getStatus());
        assertEquals("PENDING", reload(lesson2).getStatus());
        assertEquals("DEFERRED_PENDING", reload(deferred.getId()).getStatus());
        assertEquals("UNPAID", billMapper.selectById(billId).getStatus());
        assertEquals(40000, billMapper.selectById(billId).getTotalAmount());
    }
}
