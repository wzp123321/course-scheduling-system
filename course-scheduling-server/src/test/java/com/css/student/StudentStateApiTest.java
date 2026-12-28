package com.css.student;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.billing.entity.Bill;
import com.css.billing.entity.Refund;
import com.css.billing.entity.RefundItem;
import com.css.billing.entity.RefundPending;
import com.css.common.log.entity.OperationLog;
import com.css.lesson.entity.Lesson;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 学生状态机接口测试（tasks 3.3 / 6.8 / api-contract.md §5.6）：
 * <ul>
 *   <li>close / pause / resume / reopen / withdraw 五个端点的响应形状、状态流转与操作记录；</li>
 *   <li>全部非法前置状态 42206、归属/不存在 40401、参数校验 40001、来源端 40003；</li>
 *   <li>退课整退结算分支：PAID 生成退费单、UNPAID 已上 0 取消、UNPAID 已上大于 0 重算、</li>
 *   <li>未计费已上课次线下收取提示、PARTIAL 折价转未挂账（Q28 同时执行）、活课次作废与主/关联日志。</li>
 * </ul>
 */
@Transactional
class StudentStateApiTest extends StudentStateTestSupport {

    // ------------------------------------------------------------------ 请求辅助

    private Map<String, Object> stateBody(String remark, List<Long> attachmentIds) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (remark != null) {
            body.put("remark", remark);
        }
        if (attachmentIds != null) {
            body.put("attachmentIds", attachmentIds);
        }
        body.put("reasonType", "FAMILY");
        body.put("reasonDetail", "测试原因");
        return body;
    }

    private Map<String, Object> priceItem(long subjectId, int unitPrice) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("subjectId", subjectId);
        item.put("unitPrice", unitPrice);
        return item;
    }

    private Map<String, Object> reopenBody(long subjectId, int unitPrice) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("prices", List.of(priceItem(subjectId, unitPrice)));
        return body;
    }

    private Object requestBodyFor(String action, long chineseId) {
        if ("reopen".equals(action)) {
            return reopenBody(chineseId, 21000);
        }
        return stateBody("", List.of());
    }

    private List<String> fieldsOf(JsonNode root) {
        List<String> fields = new ArrayList<>();
        for (JsonNode error : root.path("data").path("fieldErrors")) {
            fields.add(error.path("field").asText());
        }
        return fields;
    }

    private JsonNode getStudentDetail(long teacherId, long studentId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/students/" + studentId).header("X-Source-Client", "web-admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(teacherId)))
                .andExpect(status().isOk())
                .andReturn();
        return jsonOf(result);
    }

    private JsonNode extraOf(OperationLog log) throws Exception {
        assertNotNull(log.getExtra(), "extra 不应为空");
        return objectMapper.readTree(log.getExtra());
    }

    // ------------------------------------------------------------------ close / pause / resume / reopen 接口

    @Test
    void closeEndpointReturnsStudentStateResultAndWritesStudentLog() throws Exception {
        long chineseId = chineseId();
        long mathId = seedSubject("数学", true, 2).getId();
        Student student = createStudentDirect("张结课", "ACTIVE");
        Course chineseCourse = createCourseDirect(TEACHER_A, student.getId(), chineseId, "ACTIVE", 1);
        Course mathCourse = createCourseDirect(TEACHER_A, student.getId(), mathId, "ACTIVE", 1);
        createPriceDirect(student.getId(), chineseId, 20000);
        createPriceDirect(student.getId(), mathId, 15000);
        Lesson lesson = insertLesson(TEACHER_A, student.getId(), chineseCourse.getId(),
                "PENDING", LocalDate.of(2026, 12, 5), "2026-12");
        var attachment = createAttachment(TEACHER_A, "/uploads/2026/12/close-api.png");

        JsonNode data = dataOf(postAction(TEACHER_A, student.getId(), "close",
                stateBody("API 结课", List.of(attachment.getId()))));

        assertEquals(List.of("studentId", "fromStatus", "fromStatusLabel", "toStatus", "toStatusLabel",
                        "courseIds", "affectedLessonCount", "settlement"),
                propertyNames(data));
        assertEquals(student.getId(), data.get("studentId").asLong());
        assertEquals("ACTIVE", data.get("fromStatus").asText());
        assertEquals("在读", data.get("fromStatusLabel").asText());
        assertEquals("CLOSED", data.get("toStatus").asText());
        assertEquals("结课", data.get("toStatusLabel").asText());
        assertEquals(2, data.get("courseIds").size());
        assertEquals(chineseCourse.getId(), data.get("courseIds").get(0).asLong());
        assertEquals(mathCourse.getId(), data.get("courseIds").get(1).asLong());
        assertEquals(0, data.get("affectedLessonCount").asInt());
        assertTrue(data.get("settlement").isNull());

        assertEquals("CLOSED", studentMapper.selectById(student.getId()).getStatus());
        assertEquals("CLOSED", courseMapper.selectById(chineseCourse.getId()).getStatus());
        assertEquals("CLOSED", courseMapper.selectById(mathCourse.getId()).getStatus());
        assertEquals("PENDING", lessonMapper.selectById(lesson.getId()).getStatus());
        assertEquals(0L, refundMapper.selectCount(null));

        OperationLog mainLog = singleStudentLog(student.getId(), "STUDENT_CLOSE");
        assertEquals("ACTIVE", mainLog.getFromStatus());
        assertEquals("CLOSED", mainLog.getToStatus());
        assertEquals("API 结课", mainLog.getRemark());
        assertEquals("web-admin", mainLog.getSourceClient());
        assertEquals(List.of(attachment.getId()), attachmentIdsOfLog(mainLog.getId()));
        assertEquals(1L, logsOfStudent(student.getId()).size());
    }

    @Test
    void pauseAndResumeEndpointsToggleStudentAndLessons() throws Exception {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "暂停恢复接口", "ACTIVE", chineseId, 20000);
        long studentId = student.getId();
        long courseId = courseOf(studentId, chineseId).getId();
        Lesson pending1 = insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                LocalDate.of(2026, 12, 5), "2026-12");
        Lesson pending2 = insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                LocalDate.of(2026, 12, 6), "2026-12");
        Lesson completed = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                LocalDate.of(2026, 12, 7), "2026-12");

        JsonNode pauseData = dataOf(postAction(TEACHER_A, studentId, "pause", stateBody("API 暂停", List.of())));
        assertEquals("ACTIVE", pauseData.get("fromStatus").asText());
        assertEquals("PAUSED", pauseData.get("toStatus").asText());
        assertEquals("暂停", pauseData.get("toStatusLabel").asText());
        assertEquals(courseId, pauseData.get("courseIds").get(0).asLong());
        assertEquals(2, pauseData.get("affectedLessonCount").asInt());
        assertTrue(pauseData.get("settlement").isNull());
        assertEquals("PAUSED", studentMapper.selectById(studentId).getStatus());
        for (Lesson lesson : List.of(pending1, pending2)) {
            Lesson saved = lessonMapper.selectById(lesson.getId());
            assertEquals("PENDING", saved.getStatus());
            assertTrue(saved.getPausedPending());
            assertEquals(1L, logsOfObjectAction("LESSON", lesson.getId(), "LESSON_PAUSE_PENDING").size());
        }
        singleStudentLog(studentId, "STUDENT_PAUSE");

        JsonNode resumeData = dataOf(postAction(TEACHER_A, studentId, "resume", stateBody("API 恢复", List.of())));
        assertEquals("PAUSED", resumeData.get("fromStatus").asText());
        assertEquals("ACTIVE", resumeData.get("toStatus").asText());
        assertEquals("在读", resumeData.get("toStatusLabel").asText());
        assertEquals(courseId, resumeData.get("courseIds").get(0).asLong());
        assertEquals(2, resumeData.get("affectedLessonCount").asInt());
        assertTrue(resumeData.get("settlement").isNull());
        assertEquals("ACTIVE", studentMapper.selectById(studentId).getStatus());
        for (Lesson lesson : List.of(pending1, pending2)) {
            Lesson saved = lessonMapper.selectById(lesson.getId());
            assertEquals("DEFERRED_PENDING", saved.getStatus());
            assertFalse(saved.getPausedPending());
            assertNull(saved.getLessonDate());
            assertEquals("2026-12", saved.getBelongMonth());
            assertEquals(1L, logsOfObjectAction("LESSON", lesson.getId(), "LESSON_PAUSE_RESUME").size());
        }
        assertEquals("COMPLETED", lessonMapper.selectById(completed.getId()).getStatus());
        assertEquals(0L, logsOfObject("LESSON", completed.getId()).size());
        singleStudentLog(studentId, "STUDENT_RESUME");
        assertEquals(6L, logsOfStudent(studentId).size());
    }

    @Test
    void reopenEndpointUpdatesPricesAndCreatesNewCourseRound() throws Exception {
        long chineseId = chineseId();
        Student student = createStudentDirect("复课接口", "WITHDRAWN");
        long studentId = student.getId();
        // 退课学生的旧课程应为 CLOSED；reopen 不得改写旧课程状态
        Course oldCourse = createCourseDirect(TEACHER_A, studentId, chineseId, "CLOSED", 1);
        createPriceDirect(studentId, chineseId, 20000);
        var attachment = createAttachment(TEACHER_A, "/uploads/2026/12/reopen-api.png");
        Map<String, Object> body = reopenBody(chineseId, 22000);
        body.put("remark", "API 复课");
        body.put("attachmentIds", List.of(attachment.getId()));

        JsonNode data = dataOf(postAction(TEACHER_A, studentId, "reopen", body));
        assertEquals("WITHDRAWN", data.get("fromStatus").asText());
        assertEquals("退课", data.get("fromStatusLabel").asText());
        assertEquals("ACTIVE", data.get("toStatus").asText());
        assertEquals("在读", data.get("toStatusLabel").asText());
        assertEquals(1, data.get("courseIds").size());
        long newCourseId = data.get("courseIds").get(0).asLong();
        assertEquals(0, data.get("affectedLessonCount").asInt());
        assertTrue(data.get("settlement").isNull());

        assertEquals("ACTIVE", studentMapper.selectById(studentId).getStatus());
        Course newCourse = courseMapper.selectById(newCourseId);
        assertEquals(2, newCourse.getRound());
        assertEquals("ACTIVE", newCourse.getStatus());
        assertEquals("CLOSED", courseMapper.selectById(oldCourse.getId()).getStatus());
        StudentPrice price = studentPriceMapper.selectOne(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, studentId)
                .eq(StudentPrice::getSubjectId, chineseId));
        assertEquals(22000, price.getUnitPrice());

        OperationLog mainLog = singleStudentLog(studentId, "STUDENT_REOPEN");
        assertEquals("WITHDRAWN", mainLog.getFromStatus());
        assertEquals("ACTIVE", mainLog.getToStatus());
        assertEquals("API 复课", mainLog.getRemark());
        assertEquals(List.of(attachment.getId()), attachmentIdsOfLog(mainLog.getId()));
        assertEquals(1L, logsOfStudent(studentId).size());
    }

    // ------------------------------------------------------------------ 非法流转 / 归属 / 校验

    @Test
    void stateEndpointsRejectIllegalSourceStatesWith42206() throws Exception {
        long chineseId = chineseId();
        Map<String, List<String>> invalidStatuses = new LinkedHashMap<>();
        invalidStatuses.put("close", List.of("PAUSED", "CLOSED", "WITHDRAWN"));
        invalidStatuses.put("pause", List.of("PAUSED", "CLOSED", "WITHDRAWN"));
        invalidStatuses.put("resume", List.of("ACTIVE", "CLOSED", "WITHDRAWN"));
        invalidStatuses.put("reopen", List.of("ACTIVE", "PAUSED", "CLOSED"));
        invalidStatuses.put("withdraw", List.of("CLOSED", "WITHDRAWN"));

        for (Map.Entry<String, List<String>> entry : invalidStatuses.entrySet()) {
            for (String status : entry.getValue()) {
                Student student = createStudentWithCourse(
                        TEACHER_A, entry.getKey() + status, status, chineseId, 20000);
                JsonNode root = jsonOf(postAction(TEACHER_A, student.getId(), entry.getKey(),
                        requestBodyFor(entry.getKey(), chineseId)));
                assertEquals(42206, root.get("code").asInt(),
                        entry.getKey() + " 在状态 " + status + " 下应返回 42206: " + root);
                assertEquals(status, studentMapper.selectById(student.getId()).getStatus(),
                        "非法流转不得改变学生状态");
                assertEquals(0L, logsOfStudent(student.getId()).size(), "非法流转不得写操作记录");
            }
        }
    }

    @Test
    void stateEndpointsRejectMissingAndCrossTeacherStudentsWith40401() throws Exception {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "归属校验", "ACTIVE", chineseId, 20000);
        for (String action : List.of("close", "pause", "resume", "reopen", "withdraw")) {
            Object body = requestBodyFor(action, chineseId);
            JsonNode missing = jsonOf(postAction(TEACHER_A, MISSING_ID, action, body));
            assertEquals(40401, missing.get("code").asInt(), action + " 不存在学生应返回 40401: " + missing);
            JsonNode cross = jsonOf(postAction(TEACHER_B, student.getId(), action, body));
            assertEquals(40401, cross.get("code").asInt(), action + " 跨教师应返回 40401: " + cross);
            assertEquals(missing.get("message").asText(), cross.get("message").asText(),
                    "跨教师与不存在同文案");
        }
        assertEquals(0L, logsOfStudent(student.getId()).size());
    }

    @Test
    void stateEndpointsValidateRequestBodySourceClientAndAttachments() throws Exception {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "校验同学", "ACTIVE", chineseId, 20000);
        String path = "/api/students/" + student.getId() + "/close";

        // remark > 500 → 40001
        JsonNode tooLongRemark = jsonOf(postJson(TEACHER_A, path,
                stateBody("注".repeat(501), List.of()), SOURCE));
        assertEquals(40001, tooLongRemark.get("code").asInt(), tooLongRemark.toString());
        assertTrue(fieldsOf(tooLongRemark).contains("remark"), "应包含 remark 字段错误: " + fieldsOf(tooLongRemark));

        // attachmentIds > 3 → 40001
        List<Long> fourAttachments = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            fourAttachments.add(createAttachment(TEACHER_A, "/uploads/2026/12/many-" + i + ".png").getId());
        }
        JsonNode tooManyAttachments = jsonOf(postJson(TEACHER_A, path,
                stateBody("", fourAttachments), SOURCE));
        assertEquals(40001, tooManyAttachments.get("code").asInt(), tooManyAttachments.toString());
        assertTrue(fieldsOf(tooManyAttachments).contains("attachmentIds"),
                "应包含 attachmentIds 字段错误: " + fieldsOf(tooManyAttachments));

        // 缺 X-Source-Client → 40003
        JsonNode noSource = jsonOf(postJson(TEACHER_A, path, stateBody("", List.of()), null));
        assertEquals(40003, noSource.get("code").asInt(), noSource.toString());

        // 无令牌 → HTTP 401 + 40101
        mockMvc.perform(post(path)
                        .header("X-Source-Client", SOURCE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"remark\":\"无令牌\"}".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));

        // 以上失败均未改状态、未写记录
        assertEquals("ACTIVE", studentMapper.selectById(student.getId()).getStatus());
        assertEquals(0L, logsOfStudent(student.getId()).size());

        // 他人附件 → 40401（OperationLogger 绑定失败，主事务回滚）
        var otherTeacherAttachment = createAttachment(TEACHER_B, "/uploads/2026/12/other-teacher.png");
        JsonNode badAttachment = jsonOf(postJson(TEACHER_A, path,
                stateBody("", List.of(otherTeacherAttachment.getId())), SOURCE));
        assertEquals(40401, badAttachment.get("code").asInt(), badAttachment.toString());
    }

    // ------------------------------------------------------------------ 退课结算：PAID

    @Test
    void withdrawPaidBillGeneratesRefundVoidsLessonsAndKeepsArchive() throws Exception {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "退课已收", "ACTIVE", chineseId, 20000);
        long studentId = student.getId();
        long courseId = courseOf(studentId, chineseId).getId();
        Bill paidBill = createBill(TEACHER_A, studentId, "2026-12", 80000, "PAID");
        var billItem = createBillItem(paidBill.getId(), chineseId, "NORMAL", "2026-12", 4, 20000);
        Lesson taught1 = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                LocalDate.of(2026, 12, 5), "2026-12", paidBill.getId());
        Lesson taught2 = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                LocalDate.of(2026, 12, 6), "2026-12", paidBill.getId());
        Lesson pending = insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                LocalDate.of(2026, 12, 7), "2026-12", paidBill.getId());
        Lesson deferred = insertLesson(TEACHER_A, studentId, courseId, "DEFERRED_PENDING",
                false, null, "2026-12", paidBill.getId(), null, 0);
        var attachment = createAttachment(TEACHER_A, "/uploads/2026/12/withdraw-paid.png");

        JsonNode data = dataOf(postAction(TEACHER_A, studentId, "withdraw",
                stateBody("退课备注", List.of(attachment.getId()))));

        assertEquals(studentId, data.get("studentId").asLong());
        assertEquals("ACTIVE", data.get("fromStatus").asText());
        assertEquals("在读", data.get("fromStatusLabel").asText());
        assertEquals("WITHDRAWN", data.get("toStatus").asText());
        assertEquals("退课", data.get("toStatusLabel").asText());
        assertEquals(List.of(courseId), List.of(data.get("courseIds").get(0).asLong()));
        assertEquals(4, data.get("affectedLessonCount").asInt());

        JsonNode settlement = data.get("settlement");
        assertFalse(settlement.isNull());
        assertEquals(List.of("refunds", "cancelledBillIds", "recalculatedBills", "voidedLessonCount",
                "offlineCollectLessons", "refundPendingIds"), propertyNames(settlement));
        assertEquals(1, settlement.get("refunds").size());
        JsonNode refundBrief = settlement.get("refunds").get(0);
        assertEquals(List.of("refundId", "billId", "billMonth", "totalAmount"), propertyNames(refundBrief));
        long refundId = refundBrief.get("refundId").asLong();
        assertEquals(paidBill.getId(), refundBrief.get("billId").asLong());
        assertEquals("2026-12", refundBrief.get("billMonth").asText());
        assertEquals(40000, refundBrief.get("totalAmount").asInt());
        assertEquals(0, settlement.get("cancelledBillIds").size());
        assertEquals(0, settlement.get("recalculatedBills").size());
        assertEquals(4, settlement.get("voidedLessonCount").asInt());
        assertEquals(0, settlement.get("offlineCollectLessons").size());
        assertEquals(0, settlement.get("refundPendingIds").size());

        // 学生退课、课程结课、活课次全部作废
        assertEquals("WITHDRAWN", studentMapper.selectById(studentId).getStatus());
        assertEquals("CLOSED", courseMapper.selectById(courseId).getStatus());
        for (Lesson lesson : List.of(taught1, taught2, pending, deferred)) {
            Lesson saved = lessonMapper.selectById(lesson.getId());
            assertEquals("CANCELLED", saved.getStatus());
            assertFalse(saved.getPausedPending());
        }

        // 已收原收费单金额/明细不改
        Bill savedBill = billMapper.selectById(paidBill.getId());
        assertEquals("PAID", savedBill.getStatus());
        assertEquals(80000, savedBill.getTotalAmount());
        var savedItem = billItemMapper.selectById(billItem.getId());
        assertEquals(4, savedItem.getLessonCount());
        assertEquals(20000, savedItem.getUnitPrice());
        assertEquals(80000, savedItem.getSubtotal());

        // 退费单 + 退费明细
        Refund refund = refundMapper.selectById(refundId);
        assertNotNull(refund);
        assertEquals("PENDING_REFUND", refund.getStatus());
        assertEquals(40000, refund.getTotalAmount());
        assertNull(refund.getRefundDate());
        // Q42：退费单备注只写结算节数，不再拼接原收费单信息
        assertEquals("学生退课，结算未上 2 节", refund.getRemark());
        assertFalse(refund.getRemark().contains("2026-12"), refund.getRemark());
        assertFalse(refund.getRemark().contains("80000"), refund.getRemark());
        List<RefundItem> refundItems = refundItemMapper.selectList(new LambdaQueryWrapper<RefundItem>()
                .eq(RefundItem::getRefundId, refundId));
        assertEquals(1, refundItems.size());
        assertEquals(chineseId, refundItems.get(0).getSubjectId());
        assertEquals(2, refundItems.get(0).getLessonCount());
        assertEquals(20000, refundItems.get(0).getUnitPrice());
        assertEquals(40000, refundItems.get(0).getSubtotal());

        // 主记录绑定附件；退费单与课次记录仅写 remark
        OperationLog mainLog = singleStudentLog(studentId, "STUDENT_WITHDRAW");
        assertEquals("ACTIVE", mainLog.getFromStatus());
        assertEquals("WITHDRAWN", mainLog.getToStatus());
        assertEquals("退课备注", mainLog.getRemark());
        assertEquals("web-admin", mainLog.getSourceClient());
        assertEquals(List.of(attachment.getId()), attachmentIdsOfLog(mainLog.getId()));
        JsonNode extra = extraOf(mainLog);
        assertEquals(1, extra.get("refundCount").asInt());
        assertEquals(4, extra.get("voidedLessonCount").asInt());
        assertEquals(0, extra.get("offlineCollectCount").asInt());
        assertEquals(0, extra.get("refundPendingCount").asInt());

        List<OperationLog> refundLogs = logsOfObjectAction("REFUND", refundId, "REFUND_GENERATE");
        assertEquals(1, refundLogs.size());
        assertEquals(refund.getStudentId(), refundLogs.get(0).getStudentId());
        assertNull(refundLogs.get(0).getFromStatus());
        assertEquals("PENDING_REFUND", refundLogs.get(0).getToStatus());
        // Q42：REFUND_GENERATE 日志备注含原收费单月份与金额
        assertTrue(refundLogs.get(0).getRemark().contains("学生退课，结算未上 2 节"), refundLogs.get(0).getRemark());
        assertTrue(refundLogs.get(0).getRemark().contains("原收费单 2026-12"), refundLogs.get(0).getRemark());
        assertTrue(refundLogs.get(0).getRemark().contains("金额 80000 分"), refundLogs.get(0).getRemark());
        assertTrue(attachmentIdsOfLog(refundLogs.get(0).getId()).isEmpty());
        assertEquals(0L, logsOfObjectAction("BILL", paidBill.getId(), "BILL_CANCEL").size());
        assertEquals(0L, logsOfObjectAction("BILL", paidBill.getId(), "BILL_WITHDRAW_RECALC").size());

        for (Lesson lesson : List.of(taught1, taught2, pending, deferred)) {
            List<OperationLog> lessonLogs = logsOfObject("LESSON", lesson.getId());
            assertEquals(1, lessonLogs.size());
            assertEquals("LESSON_WITHDRAW_CANCEL", lessonLogs.get(0).getAction());
            assertEquals(lesson.getStatus(), lessonLogs.get(0).getFromStatus());
            assertEquals("CANCELLED", lessonLogs.get(0).getToStatus());
            assertEquals("退课作废", lessonLogs.get(0).getRemark());
            assertTrue(attachmentIdsOfLog(lessonLogs.get(0).getId()).isEmpty());
        }
        assertEquals(6L, logsOfStudent(studentId).size());

        // 退课后档案保留且详情仍可查看，活课次归零
        JsonNode detail = getStudentDetail(TEACHER_A, studentId);
        assertEquals(0, detail.get("code").asInt(), detail.toString());
        JsonNode profile = detail.get("data");
        assertEquals("退课已收", profile.get("name").asText());
        assertEquals("WITHDRAWN", profile.get("status").asText());
        assertEquals("退课", profile.get("statusLabel").asText());
        assertEquals("CLOSED", profile.get("courses").get(0).get("status").asText());
        assertEquals(0, profile.get("summary").get("liveLessonCount").asInt());
    }

    // ------------------------------------------------------------------ 退课结算：UNPAID 已上 0 节

    @Test
    void withdrawUnpaidBillWithZeroTaughtLessonsCancelsBill() throws Exception {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "退课未上", "ACTIVE", chineseId, 20000);
        long studentId = student.getId();
        long courseId = courseOf(studentId, chineseId).getId();
        Bill unpaidBill = createBill(TEACHER_A, studentId, "2026-12", 80000, "UNPAID");
        var billItem = createBillItem(unpaidBill.getId(), chineseId, "NORMAL", "2026-12", 4, 20000);
        List<Lesson> lessons = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            lessons.add(insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                    LocalDate.of(2026, 12, 5 + i), "2026-12", unpaidBill.getId()));
        }

        JsonNode data = dataOf(postAction(TEACHER_A, studentId, "withdraw", Map.of()));
        assertEquals("WITHDRAWN", data.get("toStatus").asText());
        assertEquals(4, data.get("affectedLessonCount").asInt());

        JsonNode settlement = data.get("settlement");
        assertEquals(0, settlement.get("refunds").size());
        assertEquals(1, settlement.get("cancelledBillIds").size());
        assertEquals(unpaidBill.getId(), settlement.get("cancelledBillIds").get(0).asLong());
        assertEquals(0, settlement.get("recalculatedBills").size());
        assertEquals(4, settlement.get("voidedLessonCount").asInt());
        assertEquals(0, settlement.get("offlineCollectLessons").size());
        assertEquals(0, settlement.get("refundPendingIds").size());

        // 收费单取消但原金额/明细留痕不变
        Bill savedBill = billMapper.selectById(unpaidBill.getId());
        assertEquals("CANCELLED", savedBill.getStatus());
        assertEquals(80000, savedBill.getTotalAmount());
        var savedItem = billItemMapper.selectById(billItem.getId());
        assertEquals(4, savedItem.getLessonCount());
        assertEquals(80000, savedItem.getSubtotal());
        assertEquals(0L, refundMapper.selectCount(null));
        for (Lesson lesson : lessons) {
            assertEquals("CANCELLED", lessonMapper.selectById(lesson.getId()).getStatus());
        }

        // 主记录未填备注 → 自动摘要
        OperationLog mainLog = singleStudentLog(studentId, "STUDENT_WITHDRAW");
        assertEquals("ACTIVE", mainLog.getFromStatus());
        assertEquals("WITHDRAWN", mainLog.getToStatus());
        assertEquals("退课结算：生成退费单 0 张；线下收取课次 0 节", mainLog.getRemark());
        assertTrue(attachmentIdsOfLog(mainLog.getId()).isEmpty());

        List<OperationLog> billLogs = logsOfObjectAction("BILL", unpaidBill.getId(), "BILL_CANCEL");
        assertEquals(1, billLogs.size());
        assertEquals("UNPAID", billLogs.get(0).getFromStatus());
        assertEquals("CANCELLED", billLogs.get(0).getToStatus());
        assertEquals("退课取消：已上 0 节", billLogs.get(0).getRemark());
        assertTrue(attachmentIdsOfLog(billLogs.get(0).getId()).isEmpty());
        for (Lesson lesson : lessons) {
            assertEquals(1L, logsOfObject("LESSON", lesson.getId()).size());
        }
        assertEquals(6L, logsOfStudent(studentId).size());
    }

    // ------------------------------------------------------------------ 退课结算：UNPAID 已上大于 0 节重算

    @Test
    void withdrawUnpaidBillWithTaughtLessonsRecalculatesAndKeepsUnpaid() throws Exception {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "退课已上", "ACTIVE", chineseId, 10000);
        long studentId = student.getId();
        long courseId = courseOf(studentId, chineseId).getId();
        Bill unpaidBill = createBill(TEACHER_A, studentId, "2027-01", 80000, "UNPAID");
        var billItem = createBillItem(unpaidBill.getId(), chineseId, "NORMAL", "2027-01", 8, 10000);
        Lesson completed1 = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                LocalDate.of(2027, 1, 3), "2027-01", unpaidBill.getId());
        Lesson completed2 = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                LocalDate.of(2027, 1, 4), "2027-01", unpaidBill.getId());
        Lesson partial = insertLesson(TEACHER_A, studentId, courseId, "PARTIAL",
                false, LocalDate.of(2027, 1, 5), "2027-01", unpaidBill.getId(), "BILLED", 5000);
        createBillDeduction(unpaidBill.getId(), partial.getId(), studentId, chineseId, 5000, "2027-01");
        List<Lesson> pendingLessons = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            pendingLessons.add(insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                    LocalDate.of(2027, 1, 6 + i), "2027-01", unpaidBill.getId()));
        }

        JsonNode data = dataOf(postAction(TEACHER_A, studentId, "withdraw", stateBody("退课重算", List.of())));
        assertEquals("WITHDRAWN", data.get("toStatus").asText());
        assertEquals(8, data.get("affectedLessonCount").asInt());

        JsonNode settlement = data.get("settlement");
        assertEquals(0, settlement.get("refunds").size());
        assertEquals(0, settlement.get("cancelledBillIds").size());
        assertEquals(0, settlement.get("refundPendingIds").size());
        assertEquals(1, settlement.get("recalculatedBills").size());
        JsonNode recalculated = settlement.get("recalculatedBills").get(0);
        assertEquals(List.of("billId", "month", "oldTotalAmount", "newTotalAmount", "items"),
                propertyNames(recalculated));
        assertEquals(unpaidBill.getId(), recalculated.get("billId").asLong());
        assertEquals("2027-01", recalculated.get("month").asText());
        assertEquals(80000, recalculated.get("oldTotalAmount").asInt());
        assertEquals(25000, recalculated.get("newTotalAmount").asInt());
        assertEquals(1, recalculated.get("items").size());
        JsonNode recalculatedItem = recalculated.get("items").get(0);
        assertEquals(List.of("id", "subjectId", "subjectName", "itemType", "itemTypeLabel", "sourceMonth",
                        "lessonCount", "unitPrice", "subtotal"),
                propertyNames(recalculatedItem));
        assertEquals(billItem.getId(), recalculatedItem.get("id").asLong());
        assertEquals("语文", recalculatedItem.get("subjectName").asText());
        assertEquals("NORMAL", recalculatedItem.get("itemType").asText());
        assertEquals("正常计费", recalculatedItem.get("itemTypeLabel").asText());
        assertEquals("2027-01", recalculatedItem.get("sourceMonth").asText());
        assertEquals(3, recalculatedItem.get("lessonCount").asInt());
        assertEquals(10000, recalculatedItem.get("unitPrice").asInt());
        assertEquals(30000, recalculatedItem.get("subtotal").asInt());
        assertEquals(8, settlement.get("voidedLessonCount").asInt());
        assertEquals(0, settlement.get("offlineCollectLessons").size());

        // 收费单保留未收，仅按已上 3 节重算，扣减折价后总额不为负
        Bill savedBill = billMapper.selectById(unpaidBill.getId());
        assertEquals("UNPAID", savedBill.getStatus());
        assertEquals(25000, savedBill.getTotalAmount());
        assertNull(savedBill.getPaidDate());
        var savedItem = billItemMapper.selectById(billItem.getId());
        assertEquals(3, savedItem.getLessonCount());
        assertEquals(30000, savedItem.getSubtotal());
        assertEquals(0L, refundMapper.selectCount(null));
        assertEquals(0L, refundPendingMapper.selectCount(null));

        OperationLog mainLog = singleStudentLog(studentId, "STUDENT_WITHDRAW");
        assertEquals("退课重算", mainLog.getRemark());
        JsonNode extra = extraOf(mainLog);
        assertEquals(0, extra.get("refundCount").asInt());
        assertEquals(8, extra.get("voidedLessonCount").asInt());
        assertEquals(0, extra.get("offlineCollectCount").asInt());
        assertEquals(0, extra.get("refundPendingCount").asInt());

        List<OperationLog> billLogs = logsOfObjectAction("BILL", unpaidBill.getId(), "BILL_WITHDRAW_RECALC");
        assertEquals(1, billLogs.size());
        assertEquals("UNPAID", billLogs.get(0).getFromStatus());
        assertEquals("UNPAID", billLogs.get(0).getToStatus());
        assertTrue(billLogs.get(0).getRemark().contains("2027-01"));
        assertTrue(billLogs.get(0).getRemark().contains("已上 3 节"));
        JsonNode billExtra = extraOf(billLogs.get(0));
        assertEquals(80000, billExtra.get("oldTotalAmount").asInt());
        assertEquals(25000, billExtra.get("newTotalAmount").asInt());
        assertEquals(3, billExtra.get("taughtCount").asInt());
        assertTrue(attachmentIdsOfLog(billLogs.get(0).getId()).isEmpty());

        for (Lesson lesson : List.of(completed1, completed2, partial, pendingLessons.get(0))) {
            assertEquals("CANCELLED", lessonMapper.selectById(lesson.getId()).getStatus());
        }
        assertEquals(10L, logsOfStudent(studentId).size());
    }

    // ------------------------------------------------------------------ 退课结算：未计费课次 + 折价转未挂账

    @Test
    void withdrawReportsOfflineCollectAndConvertsPendingDeductionsSimultaneously() throws Exception {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "退课未计费", "ACTIVE", chineseId, 20000);
        long studentId = student.getId();
        long courseId = courseOf(studentId, chineseId).getId();
        Lesson completed = insertLesson(TEACHER_A, studentId, courseId, "COMPLETED",
                LocalDate.of(2027, 1, 3), "2027-01");
        Lesson partial = insertLesson(TEACHER_A, studentId, courseId, "PARTIAL",
                false, LocalDate.of(2027, 1, 4), "2027-01", null, "PENDING", 5000);
        Lesson pending = insertLesson(TEACHER_A, studentId, courseId, "PENDING",
                LocalDate.of(2027, 1, 5), "2027-01");
        Lesson deferred = insertLesson(TEACHER_A, studentId, courseId, "DEFERRED_PENDING",
                false, null, "2027-01", null, null, 0);
        Lesson dead = insertLesson(TEACHER_A, studentId, courseId, "CANCELLED",
                LocalDate.of(2027, 1, 6), "2027-01");

        JsonNode data = dataOf(postAction(TEACHER_A, studentId, "withdraw", Map.of()));
        assertEquals("WITHDRAWN", data.get("toStatus").asText());
        assertEquals(4, data.get("affectedLessonCount").asInt());

        JsonNode settlement = data.get("settlement");
        assertEquals(0, settlement.get("refunds").size());
        assertEquals(0, settlement.get("cancelledBillIds").size());
        assertEquals(0, settlement.get("recalculatedBills").size());
        assertEquals(4, settlement.get("voidedLessonCount").asInt());
        assertEquals(2, settlement.get("offlineCollectLessons").size());
        JsonNode offlineFirst = settlement.get("offlineCollectLessons").get(0);
        JsonNode offlineSecond = settlement.get("offlineCollectLessons").get(1);
        assertEquals(List.of("lessonId", "lessonDate", "subjectId", "subjectName", "unitPrice"),
                propertyNames(offlineFirst));
        assertEquals(completed.getId(), offlineFirst.get("lessonId").asLong());
        assertEquals("2027-01-03", offlineFirst.get("lessonDate").asText());
        assertEquals(chineseId, offlineFirst.get("subjectId").asLong());
        assertEquals("语文", offlineFirst.get("subjectName").asText());
        assertEquals(20000, offlineFirst.get("unitPrice").asInt());
        // Q28 默认：PARTIAL 既提示按当前单价线下全额收取，又转未挂账退款
        assertEquals(partial.getId(), offlineSecond.get("lessonId").asLong());
        assertEquals("2027-01-04", offlineSecond.get("lessonDate").asText());
        assertEquals(20000, offlineSecond.get("unitPrice").asInt());
        assertEquals(1, settlement.get("refundPendingIds").size());
        long refundPendingId = settlement.get("refundPendingIds").get(0).asLong();

        // 未挂账退款落库
        RefundPending refundPending = refundPendingMapper.selectById(refundPendingId);
        assertNotNull(refundPending);
        assertEquals(TEACHER_A, refundPending.getTeacherId());
        assertEquals(studentId, refundPending.getStudentId());
        assertEquals(partial.getId(), refundPending.getSourceLessonId());
        assertEquals("2027-01", refundPending.getSourceMonth());
        assertEquals(5000, refundPending.getAmount());
        assertEquals("PENDING", refundPending.getStatus());
        assertEquals(0L, refundMapper.selectCount(null));
        assertEquals(0L, billMapper.selectCount(null));

        // 课次：活记录全部作废，死记录不受影响；PARTIAL 折价状态已转未挂账
        assertEquals("CANCELLED", lessonMapper.selectById(completed.getId()).getStatus());
        Lesson savedPartial = lessonMapper.selectById(partial.getId());
        assertEquals("CANCELLED", savedPartial.getStatus());
        assertEquals("UNBILLED_REFUND", savedPartial.getDeductionState());
        assertEquals("CANCELLED", lessonMapper.selectById(pending.getId()).getStatus());
        assertEquals("CANCELLED", lessonMapper.selectById(deferred.getId()).getStatus());
        assertEquals("CANCELLED", lessonMapper.selectById(dead.getId()).getStatus());

        // 主记录自动摘要 + 附件不绑定到关联记录
        OperationLog mainLog = singleStudentLog(studentId, "STUDENT_WITHDRAW");
        assertEquals("ACTIVE", mainLog.getFromStatus());
        assertEquals("WITHDRAWN", mainLog.getToStatus());
        assertEquals("退课结算：生成退费单 0 张；线下收取课次 2 节", mainLog.getRemark());
        JsonNode extra = extraOf(mainLog);
        assertEquals(0, extra.get("refundCount").asInt());
        assertEquals(4, extra.get("voidedLessonCount").asInt());
        assertEquals(2, extra.get("offlineCollectCount").asInt());
        assertEquals(1, extra.get("refundPendingCount").asInt());
        assertTrue(attachmentIdsOfLog(mainLog.getId()).isEmpty());

        List<OperationLog> pendingLogs = logsOfObjectAction("REFUND_PENDING", refundPendingId,
                "REFUND_PENDING_GENERATE");
        assertEquals(1, pendingLogs.size());
        assertNull(pendingLogs.get(0).getFromStatus());
        assertEquals("PENDING", pendingLogs.get(0).getToStatus());
        assertTrue(pendingLogs.get(0).getRemark().contains("2027-01"));
        assertTrue(attachmentIdsOfLog(pendingLogs.get(0).getId()).isEmpty());

        // 未计费已上课次作废 remark 注明线下收取；其他课次写「退课作废」
        for (Lesson lesson : List.of(completed, partial)) {
            List<OperationLog> lessonLogs = logsOfObject("LESSON", lesson.getId());
            assertEquals(1, lessonLogs.size());
            assertEquals("LESSON_WITHDRAW_CANCEL", lessonLogs.get(0).getAction());
            assertEquals(lesson.getStatus(), lessonLogs.get(0).getFromStatus());
            assertTrue(lessonLogs.get(0).getRemark().contains("线下向家长收取"),
                    lessonLogs.get(0).getRemark());
        }
        for (Lesson lesson : List.of(pending, deferred)) {
            List<OperationLog> lessonLogs = logsOfObject("LESSON", lesson.getId());
            assertEquals(1, lessonLogs.size());
            assertEquals("退课作废", lessonLogs.get(0).getRemark());
        }
        assertEquals(0L, logsOfObject("LESSON", dead.getId()).size());
        assertEquals(6L, logsOfStudent(studentId).size());
    }

    // ------------------------------------------------------------------ 退课：PAUSED 合法 + 空结算

    @Test
    void withdrawFromPausedStudentWithNoBillsReturnsEmptySettlement() throws Exception {
        long chineseId = chineseId();
        Student student = createStudentWithCourse(TEACHER_A, "暂停退课", "PAUSED", chineseId, 20000);
        long studentId = student.getId();
        long courseId = courseOf(studentId, chineseId).getId();

        JsonNode data = dataOf(postAction(TEACHER_A, studentId, "withdraw",
                stateBody("暂停退课备注", List.of())));
        assertEquals("PAUSED", data.get("fromStatus").asText());
        assertEquals("暂停", data.get("fromStatusLabel").asText());
        assertEquals("WITHDRAWN", data.get("toStatus").asText());
        assertEquals(0, data.get("affectedLessonCount").asInt());

        JsonNode settlement = data.get("settlement");
        assertFalse(settlement.isNull());
        assertEquals(0, settlement.get("refunds").size());
        assertEquals(0, settlement.get("cancelledBillIds").size());
        assertEquals(0, settlement.get("recalculatedBills").size());
        assertEquals(0, settlement.get("voidedLessonCount").asInt());
        assertEquals(0, settlement.get("offlineCollectLessons").size());
        assertEquals(0, settlement.get("refundPendingIds").size());

        assertEquals("WITHDRAWN", studentMapper.selectById(studentId).getStatus());
        assertEquals("CLOSED", courseMapper.selectById(courseId).getStatus());
        OperationLog mainLog = singleStudentLog(studentId, "STUDENT_WITHDRAW");
        assertEquals("PAUSED", mainLog.getFromStatus());
        assertEquals("WITHDRAWN", mainLog.getToStatus());
        assertEquals("暂停退课备注", mainLog.getRemark());
        assertEquals(1L, logsOfStudent(studentId).size());
    }
}
