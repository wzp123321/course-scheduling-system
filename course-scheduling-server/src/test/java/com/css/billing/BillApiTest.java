package com.css.billing;

import com.css.billing.entity.Bill;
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

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 收费单接口（tasks 6.5 / api-contract.md §9）。
 */
@Transactional
class BillApiTest extends BillingTestSupport {

    private static final long TEACHER_A = 31L;
    private static final long TEACHER_B = 32L;

    @Test
    void pageFiltersByMonthStudentStatusAndKeyword() throws Exception {
        createTeacher("13900000031", "王老师");
        createTeacher("13900000032", "李老师");
        Student a = createStudent(TEACHER_A, "张三", 20000);
        Student b = createStudent(TEACHER_A, "李四", 20000);
        Student other = createStudent(TEACHER_B, "王五", 20000);
        createBill(TEACHER_A, a, "2026-12", 20000, "UNPAID", null);
        createBill(TEACHER_A, a, "2027-01", 40000, "PAID", LocalDate.of(2027, 1, 5));
        createBill(TEACHER_A, b, "2026-12", 30000, "CANCELLED", null);
        createBill(TEACHER_B, other, "2026-12", 50000, "UNPAID", null);

        JsonNode all = jsonOf(getJson(TEACHER_A, "/api/bills"));
        assertCode(all, 0);
        assertEquals(3, all.at("/data/total").asInt());
        assertEquals(3, all.at("/data/list").size());
        assertEquals("2027-01", all.at("/data/list/0/month").asText(), "month DESC, id DESC");
        assertEquals("已收", all.at("/data/list/0/statusLabel").asText());

        assertEquals(1, jsonOf(getJson(TEACHER_A, "/api/bills", "month", "2026-12", "status", "UNPAID"))
                .at("/data/total").asInt());
        assertEquals(1, jsonOf(getJson(TEACHER_A, "/api/bills", "studentId", String.valueOf(b.getId())))
                .at("/data/total").asInt());
        assertEquals(2, jsonOf(getJson(TEACHER_A, "/api/bills", "keyword", "张三"))
                .at("/data/total").asInt(), "张三有两张收费单");
        assertEquals(2, jsonOf(getJson(TEACHER_A, "/api/bills", "page", "1", "size", "2"))
                .at("/data/list").size());
        assertEquals(40002, jsonOf(getJson(TEACHER_A, "/api/bills", "month", "2026-1")).get("code").asInt());
        assertEquals(40001, jsonOf(getJson(TEACHER_A, "/api/bills", "status", "NOT_A_STATUS")).get("code").asInt());
    }

    @Test
    void detailIncludesItemsDeductionsAndOperationLogs() throws Exception {
        createTeacher("13900000031", "王老师");
        Student student = createStudent(TEACHER_A, "赵六", 20000);
        Bill bill = createBill(TEACHER_A, student, "2026-12", 15000, "UNPAID", null);
        createBillItem(bill.getId(), 20000, 1, "NORMAL", "2026-12");
        var lesson = createPartialLesson(TEACHER_A, student, "2026-11", LocalDate.of(2026, 11, 5), 5000);
        createBillDeduction(bill.getId(), lesson.getId(), student.getId(), 5000, "2026-11");

        JsonNode detail = jsonOf(getJson(TEACHER_A, "/api/bills/" + bill.getId()));
        assertCode(detail, 0);
        assertEquals(15000, detail.at("/data/totalAmount").asInt());
        assertEquals(1, detail.at("/data/items").size());
        assertEquals("语文", detail.at("/data/items/0/subjectName").asText());
        assertEquals(1, detail.at("/data/deductions").size());
        assertEquals(5000, detail.at("/data/deductionTotal").asInt());
        assertEquals("2026-11", detail.at("/data/deductions/0/sourceMonth").asText());
        assertTrue(detail.at("/data/operationLogs").isArray());
    }

    @Test
    void markPaidBindsAttachmentAndLogsThenRevokeClearsPaidDate() throws Exception {
        createTeacher("13900000031", "王老师");
        Student student = createStudent(TEACHER_A, "钱七", 20000);
        Bill bill = createBill(TEACHER_A, student, "2026-12", 20000, "UNPAID", null);
        Long attachmentId = createAttachment(TEACHER_A, "/uploads/2026/12/pay.png");

        MvcResult paidResult = postJson(TEACHER_A, "/api/bills/" + bill.getId() + "/mark-paid",
                Map.of("paidDate", "2026-12-20", "remark", "已收现金", "attachmentIds", List.of(attachmentId)), SOURCE);
        JsonNode paid = jsonOf(paidResult);
        assertCode(paid, 0);
        assertEquals("PAID", paid.at("/data/status").asText());
        assertEquals("2026-12-20", paid.at("/data/paidDate").asText());
        assertEquals("已收现金", paid.at("/data/remark").asText());
        assertEquals(1, paid.at("/data/operationLogs").size());
        assertEquals("BILL_MARK_PAID", paid.at("/data/operationLogs/0/action").asText());
        assertEquals("2026-12-20", paid.at("/data/operationLogs/0/extra/paidDate").asText());

        List<OperationLogRow> logs = logs(TEACHER_A, student.getId(), OperationObjectType.BILL, bill.getId());
        assertEquals(1, logs.size());
        assertEquals(SOURCE, logs.get(0).getSourceClient());
        assertNotNull(attachmentMapper.selectById(attachmentId).getLogId(), "附件应绑定到操作记录");
        assertEquals(logs.get(0).getId(), attachmentMapper.selectById(attachmentId).getLogId());

        MvcResult revokedResult = postJson(TEACHER_A, "/api/bills/" + bill.getId() + "/revoke-paid",
                Map.of("remark", "收款撤销"), SOURCE_WORKBENCH);
        JsonNode revoked = jsonOf(revokedResult);
        assertCode(revoked, 0);
        assertEquals("UNPAID", revoked.at("/data/status").asText());
        assertTrue(revoked.at("/data/paidDate").isNull(), "撤销后收款日期清空");
        assertEquals(20000, revoked.at("/data/totalAmount").asInt(), "金额不变");
        assertEquals(2, revoked.at("/data/operationLogs").size());
        assertEquals("BILL_REVOKE_PAID", revoked.at("/data/operationLogs/0/action").asText());
        assertEquals("2026-12-20", revoked.at("/data/operationLogs/0/extra/originalPaidDate").asText());
    }

    @Test
    void rejectsIllegalStateTransitions() throws Exception {
        createTeacher("13900000031", "王老师");
        Student student = createStudent(TEACHER_A, "孙八", 20000);
        Bill paid = createBill(TEACHER_A, student, "2026-12", 20000, "PAID", LocalDate.of(2026, 12, 18));
        Bill unpaid = createBill(TEACHER_A, student, "2027-01", 20000, "UNPAID", null);

        JsonNode markPaidOnPaid = jsonOf(postJson(TEACHER_A,
                "/api/bills/" + paid.getId() + "/mark-paid",
                Map.of("paidDate", "2026-12-20"), SOURCE));
        assertEquals(42205, markPaidOnPaid.get("code").asInt());
        JsonNode revokeOnUnpaid = jsonOf(postJson(TEACHER_A,
                "/api/bills/" + unpaid.getId() + "/revoke-paid", Map.of(), SOURCE));
        assertEquals(42205, revokeOnUnpaid.get("code").asInt());
        JsonNode futureDate = jsonOf(postJson(TEACHER_A,
                "/api/bills/" + unpaid.getId() + "/mark-paid",
                Map.of("paidDate", "2099-01-01"), SOURCE));
        assertEquals(40001, futureDate.get("code").asInt());
    }

    @Test
    void crossTeacher404AndAuthChecks() throws Exception {
        createTeacher("13900000031", "王老师");
        createTeacher("13900000032", "李老师");
        Student student = createStudent(TEACHER_A, "周九", 20000);
        Bill bill = createBill(TEACHER_A, student, "2026-12", 20000, "UNPAID", null);

        assertEquals(40401, jsonOf(getJson(TEACHER_B, "/api/bills/" + bill.getId())).get("code").asInt());
        assertEquals(40401, jsonOf(postJson(TEACHER_B, "/api/bills/" + bill.getId() + "/mark-paid",
                Map.of("paidDate", "2026-12-20"), SOURCE)).get("code").asInt());

        // 写请求缺 X-Source-Client → 40003
        MvcResult noSource = mockMvc.perform(post("/api/bills/" + bill.getId() + "/mark-paid")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("paidDate", "2026-12-20"))))
                .andExpect(status().isOk()).andReturn();
        assertEquals(40003, jsonOf(noSource).get("code").asInt());

        // 无令牌 → HTTP 401 + 40101
        MvcResult noToken = mockMvc.perform(post("/api/bills/" + bill.getId() + "/mark-paid")
                        .header("X-Source-Client", SOURCE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("paidDate", "2026-12-20"))))
                .andExpect(status().isUnauthorized()).andReturn();
        assertEquals(40101, jsonOf(noToken).get("code").asInt());
    }
}
