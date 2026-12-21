package com.css.billing;

import com.css.billing.entity.RefundPending;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.log.vo.OperationLogRow;
import com.css.lesson.entity.Lesson;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 未挂账退款接口（tasks 6.7 / api-contract.md §11）。
 */
@Transactional
class RefundPendingApiTest extends BillingTestSupport {

    private static final long TEACHER_A = 51L;
    private static final long TEACHER_B = 52L;

    @Test
    void pendingListCrossesMonthsAndHidesAfterTransfer() throws Exception {
        createTeacher("13900000051", "王老师");
        Student student = createStudent(TEACHER_A, "甲", 20000);
        Lesson oldLesson = createPartialLesson(TEACHER_A, student, "2026-08", LocalDate.of(2026, 8, 10), 15000);
        RefundPending old = createRefundPending(TEACHER_A, student, oldLesson, "PENDING");
        Lesson doneLesson = createPartialLesson(TEACHER_A, student, "2026-09", LocalDate.of(2026, 9, 11), 12000);
        RefundPending done = createRefundPending(TEACHER_A, student, doneLesson, "PROCESSED");

        JsonNode all = jsonOf(getJson(TEACHER_A, "/api/refund-pendings"));
        assertCode(all, 0);
        assertEquals(2, all.at("/data/total").asInt());
        assertEquals("2026-08", all.at("/data/list/1/sourceMonth").asText(), "跨月仍显示");
        assertEquals(1, jsonOf(getJson(TEACHER_A, "/api/refund-pendings", "status", "PENDING"))
                .at("/data/total").asInt());
        assertEquals(1, jsonOf(getJson(TEACHER_A, "/api/refund-pendings", "status", "PROCESSED"))
                .at("/data/total").asInt());
        assertEquals(2, jsonOf(getJson(TEACHER_A, "/api/refund-pendings",
                "studentId", String.valueOf(student.getId()))).at("/data/total").asInt(), "该学生有两条未挂账退款");

        Long attachmentId = createAttachment(TEACHER_A, "/uploads/2026/12/transfer.png");
        JsonNode transferred = jsonOf(postJson(TEACHER_A,
                "/api/refund-pendings/" + old.getId() + "/transfer",
                Map.of("remark", "已微信转账", "attachmentIds", List.of(attachmentId)), SOURCE));
        assertCode(transferred, 0);
        assertEquals("PROCESSED", transferred.at("/data/status").asText());
        assertEquals("已微信转账", transferred.at("/data/remark").asText());
        assertNotNull(transferred.at("/data/processedAt").asText());

        JsonNode pendingAfter = jsonOf(getJson(TEACHER_A, "/api/refund-pendings", "status", "PENDING"));
        assertEquals(0, pendingAfter.at("/data/total").asInt(), "处理后从待办消失");
        List<OperationLogRow> logs = logs(TEACHER_A, student.getId(), OperationObjectType.REFUND_PENDING, old.getId());
        assertEquals(1, logs.size());
        assertEquals(OperationAction.REFUND_PENDING_PROCESS.getCode(), logs.get(0).getAction());
        assertEquals(logs.get(0).getId(), attachmentMapper.selectById(attachmentId).getLogId());
        assertTrue(logs.get(0).getExtra().contains("processedAt"));
        assertEquals(done.getId(), jsonOf(getJson(TEACHER_A, "/api/refund-pendings", "status", "PROCESSED"))
                .at("/data/list/0/id").asLong());
    }

    @Test
    void rejectsIllegalState404AndAuth() throws Exception {
        createTeacher("13900000051", "王老师");
        createTeacher("13900000052", "李老师");
        Student student = createStudent(TEACHER_A, "乙", 20000);
        Lesson lesson = createPartialLesson(TEACHER_A, student, "2026-10", LocalDate.of(2026, 10, 10), 15000);
        RefundPending pending = createRefundPending(TEACHER_A, student, lesson, "PENDING");
        // 同一来源课次唯一键限制：已处理记录用另一课次构造
        Lesson lesson2 = createPartialLesson(TEACHER_A, student, "2026-10", LocalDate.of(2026, 10, 11), 12000);
        RefundPending done = createRefundPending(TEACHER_A, student, lesson2, "PROCESSED");

        assertEquals(42205, jsonOf(postJson(TEACHER_A, "/api/refund-pendings/" + done.getId() + "/transfer",
                Map.of(), SOURCE)).get("code").asInt());
        assertEquals(40401, jsonOf(postJson(TEACHER_B, "/api/refund-pendings/" + pending.getId() + "/transfer",
                Map.of(), SOURCE)).get("code").asInt());

        MvcResult noSource = mockMvc.perform(post("/api/refund-pendings/" + pending.getId() + "/transfer")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TEACHER_A))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("remark", "x"))))
                .andExpect(status().isOk()).andReturn();
        assertEquals(40003, jsonOf(noSource).get("code").asInt());

        MvcResult noToken = mockMvc.perform(post("/api/refund-pendings/" + pending.getId() + "/transfer")
                        .header("X-Source-Client", SOURCE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("remark", "x"))))
                .andExpect(status().isUnauthorized()).andReturn();
        assertEquals(40101, jsonOf(noToken).get("code").asInt());
    }
}
