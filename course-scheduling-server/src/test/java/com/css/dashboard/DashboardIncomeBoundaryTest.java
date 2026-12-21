package com.css.dashboard;

import com.css.auth.entity.Teacher;
import com.css.billing.entity.Bill;
import com.css.student.entity.Student;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 看板实收口径边界补测（api-contract §13.1）：
 * 实收只统计收款日落在统计月内（首日/末日均含）的已收账单；撤销收款后实收扣减，重新标记已收后恢复计入。
 */
class DashboardIncomeBoundaryTest extends DashboardTestSupport {

    private static final String MONTH = "2026-07";

    @Test
    void actualIncomeHonorsPaidDateBoundariesAndRevokeSubtractsImmediately() throws Exception {
        Teacher teacher = createTeacher("看板口径老师");
        long teacherId = teacher.getId();
        Student studentFirst = createStudent("甲", "ACTIVE");
        Student studentLast = createStudent("乙", "ACTIVE");
        Student studentPrev = createStudent("丙", "ACTIVE");
        Student studentUnpaid = createStudent("丁", "ACTIVE");

        Bill firstDay = createBill(teacherId, studentFirst.getId(), MONTH, 10000, "PAID", LocalDate.of(2026, 7, 1));
        createBill(teacherId, studentLast.getId(), MONTH, 20000, "PAID", LocalDate.of(2026, 7, 31));
        createBill(teacherId, studentPrev.getId(), MONTH, 40000, "PAID", LocalDate.of(2026, 6, 30));
        Bill unpaid = createBill(teacherId, studentUnpaid.getId(), MONTH, 30000, "UNPAID", null);

        JsonNode before = dataOf(getResult(teacherId, "/api/dashboard/stats", "month", MONTH));
        assertEquals(30000, before.path("actualIncome").asInt(),
                "仅首日 10000 + 末日 20000 计入，上月收款日与未收不计");

        // 撤销首日已收 → 实收立即扣减 10000
        JsonNode revoked = postJson(teacherId, "/api/bills/" + firstDay.getId() + "/revoke-paid",
                Map.of("remark", "撤销收款"));
        assertEquals(0, revoked.get("code").asInt(), revoked.toString());
        assertEquals("UNPAID", revoked.at("/data/status").asText());
        assertTrue(revoked.at("/data/paidDate").isNull(), "撤销后收款日期清空");

        JsonNode afterRevoke = dataOf(getResult(teacherId, "/api/dashboard/stats", "month", MONTH));
        assertEquals(20000, afterRevoke.path("actualIncome").asInt(), "撤销后实收应减少 10000");

        // 将未收账单标记为本月已收 → 实收增加 30000
        JsonNode paid = postJson(teacherId, "/api/bills/" + unpaid.getId() + "/mark-paid",
                Map.of("paidDate", "2026-07-15"));
        assertEquals(0, paid.get("code").asInt(), paid.toString());
        assertEquals("PAID", paid.at("/data/status").asText());

        JsonNode afterPaid = dataOf(getResult(teacherId, "/api/dashboard/stats", "month", MONTH));
        assertEquals(50000, afterPaid.path("actualIncome").asInt(), "20000 + 30000");
    }

    private JsonNode postJson(long teacherId, String path, Object body) throws Exception {
        MockHttpServletRequestBuilder builder = post(path)
                .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                .header("X-Source-Client", "web-admin")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8));
        MvcResult result = mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
        return jsonOf(result);
    }
}
