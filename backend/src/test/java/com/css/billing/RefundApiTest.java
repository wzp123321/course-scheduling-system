package com.css.billing;

import com.css.billing.entity.Bill;
import com.css.billing.entity.Refund;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.log.vo.OperationLogRow;
import com.css.student.entity.Student;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 退费单接口（tasks 6.9 / api-contract.md §10）。
 */
@Transactional
class RefundApiTest extends BillingTestSupport {

    private static final long TEACHER_A = 41L;
    private static final long TEACHER_B = 42L;

    @Test
    void pageFiltersByStatusAndStudent() throws Exception {
        createTeacher("13900000041", "王老师");
        createTeacher("13900000042", "李老师");
        Student a = createStudent(TEACHER_A, "甲", 20000);
        Student b = createStudent(TEACHER_A, "乙", 20000);
        Bill billA = createBill(TEACHER_A, a, "2026-12", 40000, "PAID", LocalDate.of(2026, 12, 20));
        Bill billB = createBill(TEACHER_A, b, "2026-12", 40000, "PAID", LocalDate.of(2026, 12, 20));
        createRefund(TEACHER_A, a, billA, 40000, "PENDING_REFUND", null);
        createRefund(TEACHER_A, b, billB, 20000, "REFUNDED", LocalDate.of(2026, 12, 28));

        assertEquals(2, jsonOf(getJson(TEACHER_A, "/api/refunds")).at("/data/total").asInt());
        assertEquals(1, jsonOf(getJson(TEACHER_A, "/api/refunds", "status", "PENDING_REFUND"))
                .at("/data/total").asInt());
        assertEquals(1, jsonOf(getJson(TEACHER_A, "/api/refunds", "studentId", String.valueOf(a.getId())))
                .at("/data/total").asInt());
        assertEquals(1, jsonOf(getJson(TEACHER_A, "/api/refunds", "page", "1", "size", "1"))
                .at("/data/list").size());
        assertEquals(40001, jsonOf(getJson(TEACHER_A, "/api/refunds", "status", "BAD"))
                .get("code").asInt());
        assertEquals(0, jsonOf(getJson(TEACHER_B, "/api/refunds")).at("/data/total").asInt());
    }

    @Test
    void detailAndMarkRefundedKeepOriginalBillUnchanged() throws Exception {
        createTeacher("13900000041", "王老师");
        Student student = createStudent(TEACHER_A, "丙", 20000);
        Bill bill = createBill(TEACHER_A, student, "2026-12", 40000, "PAID", LocalDate.of(2026, 12, 20));
        Refund refund = createRefund(TEACHER_A, student, bill, 40000, "PENDING_REFUND", null);
        Long attachmentId = createAttachment(TEACHER_A, "/uploads/2026/12/refund.png");

        JsonNode detail = jsonOf(getJson(TEACHER_A, "/api/refunds/" + refund.getId()));
        assertCode(detail, 0);
        assertEquals(1, detail.at("/data/items").size());
        assertEquals(40000, detail.at("/data/totalAmount").asInt());
        assertEquals("2026-12", detail.at("/data/billMonth").asText());

        JsonNode marked = jsonOf(postJson(TEACHER_A, "/api/refunds/" + refund.getId() + "/mark-refunded",
                Map.of("refundDate", "2026-12-20", "remark", "已转账",
                        "attachmentIds", List.of(attachmentId)), SOURCE));
        assertCode(marked, 0);
        assertEquals("REFUNDED", marked.at("/data/status").asText());
        assertEquals("2026-12-20", marked.at("/data/refundDate").asText());
        assertEquals("系统摘要；已转账", marked.at("/data/remark").asText());
        assertEquals("REFUND_MARK_REFUNDED", marked.at("/data/operationLogs/0/action").asText());
        assertEquals("2026-12-20", marked.at("/data/operationLogs/0/extra/refundDate").asText());

        List<OperationLogRow> logs = logs(TEACHER_A, student.getId(), OperationObjectType.REFUND, refund.getId());
        assertEquals(1, logs.size());
        assertNotNull(attachmentMapper.selectById(attachmentId).getLogId());
        assertEquals(logs.get(0).getId(), attachmentMapper.selectById(attachmentId).getLogId());

        Bill unchanged = billMapper.selectById(bill.getId());
        assertEquals(40000, unchanged.getTotalAmount(), "原收费单金额不改");
        assertEquals("PAID", unchanged.getStatus());
    }

    @Test
    void rejectsIllegalState404AndAuth() throws Exception {
        createTeacher("13900000041", "王老师");
        createTeacher("13900000042", "李老师");
        Student student = createStudent(TEACHER_A, "丁", 20000);
        Bill bill = createBill(TEACHER_A, student, "2026-12", 40000, "PAID", LocalDate.of(2026, 12, 20));
        Refund refund = createRefund(TEACHER_A, student, bill, 40000, "PENDING_REFUND", null);
        Bill bill2 = createBill(TEACHER_A, student, "2027-01", 40000, "PAID", LocalDate.of(2027, 1, 20));
        Refund done = createRefund(TEACHER_A, student, bill2, 40000, "REFUNDED", LocalDate.of(2026, 12, 28));

        assertEquals(42205, jsonOf(postJson(TEACHER_A, "/api/refunds/" + done.getId() + "/mark-refunded",
                Map.of("refundDate", "2026-12-30"), SOURCE)).get("code").asInt());
        assertEquals(40401, jsonOf(getJson(TEACHER_B, "/api/refunds/" + refund.getId())).get("code").asInt());
        assertEquals(40401, jsonOf(postJson(TEACHER_B, "/api/refunds/" + refund.getId() + "/mark-refunded",
                Map.of("refundDate", "2026-12-30"), SOURCE)).get("code").asInt());

        MvcResult noSource = mockMvc.perform(post("/api/refunds/" + refund.getId() + "/mark-refunded")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("refundDate", "2026-12-30"))))
                .andExpect(status().isOk()).andReturn();
        assertEquals(40003, jsonOf(noSource).get("code").asInt());

        MvcResult noToken = mockMvc.perform(post("/api/refunds/" + refund.getId() + "/mark-refunded")
                        .header("X-Source-Client", SOURCE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("refundDate", "2026-12-30"))))
                .andExpect(status().isUnauthorized()).andReturn();
        assertEquals(40101, jsonOf(noToken).get("code").asInt());
    }
}
