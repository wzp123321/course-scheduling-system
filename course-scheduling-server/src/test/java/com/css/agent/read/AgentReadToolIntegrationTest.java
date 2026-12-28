package com.css.agent.read;

import com.css.agent.context.AgentPageContext;
import com.css.agent.policy.AgentArea;
import com.css.agent.tool.AgentToolCallExecutor;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.AgentToolRegistry;
import com.css.agent.tool.ToolCall;
import com.css.agent.tool.ToolErrorCode;
import com.css.agent.tool.ToolOutcome;
import com.css.agent.tool.ToolType;
import com.css.support.TestDatabaseInitializer;
import org.springframework.test.context.ContextConfiguration;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 只读工具集成测试（tasks 3.2–3.4）：真实 MySQL 独立测试库 + 真实 Service/Mapper，经 AgentToolCallExecutor 调用。
 * <p>独立库 course_scheduling_test_w2_tools 避免与其他集成测试相互清库。</p>
 */
@ExtendWith(SpringExtension.class)
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/course_scheduling_test_w2_tools"
                + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false"
                + "&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true&createDatabaseIfNotExist=true"
})
@ActiveProfiles("test")
@ContextConfiguration(initializers = TestDatabaseInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AgentReadToolIntegrationTest {

    private static final long TEACHER = 9001L;
    private static final long OTHER_TEACHER = 9002L;
    private static final long SUBJECT = 9300L;

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private AgentToolRegistry registry;
    @Autowired
    private AgentToolCallExecutor executor;

    private final ZoneId zone = ZoneId.of("Asia/Shanghai");
    private YearMonth current;
    private YearMonth previous;

    @BeforeEach
    void seed() {
        current = YearMonth.now(zone);
        previous = current.minusMonths(1);
        // 幂等清理
        for (String table : List.of("css_agent_tool_call")) {
            jdbc.update("DELETE FROM " + table + " WHERE run_id IN (9901,9999)");
        }
        jdbc.update("DELETE FROM css_lesson_note WHERE lesson_id BETWEEN 9500 AND 9599");
        jdbc.update("DELETE FROM css_operation_log WHERE id BETWEEN 9700 AND 9799");
        jdbc.update("DELETE FROM css_refund_pending WHERE id BETWEEN 9600 AND 9699");
        jdbc.update("DELETE FROM css_refund_item WHERE refund_id BETWEEN 9600 AND 9699");
        jdbc.update("DELETE FROM css_refund WHERE id BETWEEN 9600 AND 9699");
        jdbc.update("DELETE FROM css_bill_deduction WHERE bill_id BETWEEN 9600 AND 9699");
        jdbc.update("DELETE FROM css_bill_item WHERE bill_id BETWEEN 9600 AND 9699");
        jdbc.update("DELETE FROM css_bill WHERE id BETWEEN 9600 AND 9699");
        jdbc.update("DELETE FROM css_lesson WHERE id BETWEEN 9500 AND 9599");
        jdbc.update("DELETE FROM css_student_price WHERE student_id BETWEEN 9100 AND 9299");
        jdbc.update("DELETE FROM css_course WHERE id BETWEEN 9300 AND 9399");
        jdbc.update("DELETE FROM css_slot WHERE id BETWEEN 9400 AND 9499");
        jdbc.update("DELETE FROM css_student WHERE id BETWEEN 9100 AND 9299");
        jdbc.update("DELETE FROM css_teacher WHERE id IN (9001,9002)");
        jdbc.update("DELETE FROM css_subject WHERE id = 9300");

        jdbc.update("INSERT css_subject (id, name, enabled, sort_order) VALUES (9300, 'w2工具测试学科', 1, 99)");
        jdbc.update("INSERT css_teacher (id, phone, password_hash, name) VALUES (9001, '13900009001', 'x', '工具测试老师')");
        jdbc.update("INSERT css_teacher (id, phone, password_hash, name) VALUES (9002, '13900009002', 'x', '其他老师')");

        insertStudent(9101, "王小明", "MALE", "SENIOR_1", "北京市朝阳区建国路88号", "王爸爸", "13812341234", "第一中学",
                "内部备注：王小明需要多关注数学", "ACTIVE");
        insertStudent(9102, "王小明", "MALE", "SENIOR_2", "上海市浦东新区世纪大道1号", "", "13987654321", "第二中学",
                "第二个同名学生的备注", "PAUSED");
        insertStudent(9103, "李小红", "FEMALE", "JUNIOR_1", "", "", "", "", "", "ACTIVE");
        insertStudent(9201, "赵小刚", "MALE", "SENIOR_1", "其他老师地址", "赵家长", "13700000001", "", "其他老师备注", "ACTIVE");
        insertStudent(9202, "王小明", "MALE", "SENIOR_1", "其他老师地址2", "", "13700000002", "", "", "ACTIVE");

        insertCourse(9301, 9001, 9101);
        insertCourse(9302, 9001, 9102);
        insertCourse(9303, 9001, 9103);
        insertCourse(9304, 9002, 9201);
        insertCourse(9305, 9002, 9202);
        for (long sid : new long[]{9101, 9102, 9103, 9201}) {
            int price = sid == 9101 ? 10000 : sid == 9102 ? 12000 : sid == 9103 ? 8000 : 9000;
            jdbc.update("INSERT css_student_price (student_id, subject_id, unit_price) VALUES (?, ?, ?)", sid, SUBJECT, price);
        }
        jdbc.update("INSERT css_slot (id, teacher_id, name, start_time, end_time, sort_order) VALUES (9401, 9001, '上午', '08:00:00', '10:00:00', 1)");
        jdbc.update("INSERT css_slot (id, teacher_id, name, start_time, end_time, sort_order) VALUES (9402, 9001, '下午', '14:00:00', '16:00:00', 2)");
        jdbc.update("INSERT css_slot (id, teacher_id, name, start_time, end_time, sort_order) VALUES (9403, 9002, '其他老师时段', '09:00:00', '11:00:00', 1)");

        String cm = current.toString();
        String pm = previous.toString();
        // 当月
        insertLesson(9501, 9001, 9101, 9301, current.atDay(5).toString(), 9401L, "上午", "08:00:00", "10:00:00", 120, "COMPLETED", 9601L, 0, cm);
        insertLesson(9502, 9001, 9101, 9301, current.atDay(6).toString(), 9402L, "下午", "14:00:00", "16:00:00", 120, "PENDING", null, 0, cm);
        insertLesson(9503, 9001, 9102, 9302, current.atDay(6).toString(), 9401L, "上午", "08:00:00", "10:00:00", 120, "PENDING", null, 0, cm);
        insertLesson(9504, 9001, 9101, 9301, null, null, "", "00:00:00", "00:00:00", 120, "DEFERRED_PENDING", null, 0, cm);
        insertLesson(9505, 9001, 9102, 9302, current.atDay(7).toString(), 9401L, "上午", "08:00:00", "10:00:00", 120, "PENDING", null, 1, cm);
        insertLesson(9506, 9001, 9103, 9303, current.atDay(8).toString(), 9402L, "下午", "14:00:00", "16:00:00", 120, "LEAVE", null, 0, cm);
        // 上月
        insertLesson(9511, 9001, 9101, 9301, previous.atDay(10).toString(), 9401L, "上午", "08:00:00", "10:00:00", 120, "PENDING", null, 0, pm);
        insertLesson(9512, 9001, 9102, 9302, previous.atDay(11).toString(), 9402L, "下午", "14:00:00", "16:00:00", 120, "COMPLETED", 9602L, 0, pm);
        insertLesson(9513, 9001, 9101, 9301, previous.atDay(12).toString(), 9401L, "上午", "08:00:00", "10:00:00", 120, "PENDING", null, 1, pm);
        insertLesson(9514, 9001, 9103, 9303, previous.atDay(13).toString(), 9402L, "下午", "14:00:00", "16:00:00", 120, "COMPLETED", 9602L, 0, pm);
        // 其他老师
        insertLesson(9591, 9002, 9201, 9304, current.atDay(5).toString(), 9403L, "其他老师时段", "09:00:00", "11:00:00", 120, "PENDING", null, 0, cm);

        String longContent = "课堂表现：" + "认真听讲积极举手回答问题".repeat(40);
        jdbc.update("INSERT css_lesson_note (id, lesson_id, content, homework, feedback) VALUES (9701, 9501, ?, '作业：完成练习册第10页', '反馈：进步明显')", longContent);
        jdbc.update("INSERT css_lesson_note (id, lesson_id, content, homework, feedback) VALUES (9702, 9591, '其他老师备注原文', '', '')");

        jdbc.update("INSERT css_bill (id, teacher_id, student_id, month, total_amount, status, paid_date, remark) VALUES (9601, 9001, 9101, ?, 27500, 'UNPAID', NULL, '收费单备注原文')", cm);
        jdbc.update("INSERT css_bill (id, teacher_id, student_id, month, total_amount, status, paid_date, remark) VALUES (9602, 9001, 9103, ?, 8000, 'PAID', ?, '已收备注原文')", pm, previous.atDay(15).toString());
        jdbc.update("INSERT css_bill (id, teacher_id, student_id, month, total_amount, status, paid_date, remark) VALUES (9603, 9001, 9102, ?, 0, 'CANCELLED', NULL, '取消备注原文')", cm);
        jdbc.update("INSERT css_bill (id, teacher_id, student_id, month, total_amount, status, paid_date, remark) VALUES (9691, 9002, 9201, ?, 9000, 'UNPAID', NULL, '其他老师收费单备注')", cm);
        jdbc.update("INSERT css_bill_item (id, bill_id, subject_id, item_type, source_month, lesson_count, unit_price, subtotal) VALUES (9801, 9601, 9300, 'NORMAL', ?, 2, 10000, 20000)", pm);
        jdbc.update("INSERT css_bill_item (id, bill_id, subject_id, item_type, source_month, lesson_count, unit_price, subtotal) VALUES (9802, 9601, 9300, 'NORMAL', ?, 1, 10000, 10000)", cm);
        jdbc.update("INSERT css_bill_item (id, bill_id, subject_id, item_type, source_month, lesson_count, unit_price, subtotal) VALUES (9803, 9602, 9300, 'NORMAL', ?, 1, 8000, 8000)", pm);
        jdbc.update("INSERT css_bill_deduction (id, bill_id, lesson_id, student_id, subject_id, source_month, short_minutes, planned_minutes, deduction_amount) VALUES (9811, 9601, 9511, 9101, 9300, ?, 30, 120, 2500)", pm);

        jdbc.update("INSERT css_refund (id, teacher_id, student_id, bill_id, total_amount, status, refund_date, remark) VALUES (9651, 9001, 9103, 9602, 3000, 'PENDING_REFUND', NULL, '退费备注原文')");
        jdbc.update("INSERT css_refund (id, teacher_id, student_id, bill_id, total_amount, status, refund_date, remark) VALUES (9652, 9001, 9101, 9601, 1000, 'REFUNDED', ?, '退费备注原文2')", current.atDay(10).toString());
        jdbc.update("INSERT css_refund (id, teacher_id, student_id, bill_id, total_amount, status, refund_date, remark) VALUES (9692, 9002, 9201, 9691, 500, 'PENDING_REFUND', NULL, '其他老师退费备注')");
        jdbc.update("INSERT css_refund_item (id, refund_id, subject_id, lesson_count, unit_price, subtotal) VALUES (9851, 9651, 9300, 1, 3000, 3000)");
        jdbc.update("INSERT css_refund_item (id, refund_id, subject_id, lesson_count, unit_price, subtotal) VALUES (9852, 9652, 9300, 1, 1000, 1000)");

        jdbc.update("INSERT css_refund_pending (id, teacher_id, student_id, source_lesson_id, source_month, amount, status, processed_at, remark) VALUES (9661, 9001, 9101, 9506, ?, 1500, 'PENDING', NULL, '未挂账备注原文')", cm);
        jdbc.update("INSERT css_refund_pending (id, teacher_id, student_id, source_lesson_id, source_month, amount, status, processed_at, remark) VALUES (9662, 9001, 9102, 9512, ?, 1200, 'PROCESSED', NOW(), '未挂账备注2')", pm);
        jdbc.update("INSERT css_refund_pending (id, teacher_id, student_id, source_lesson_id, source_month, amount, status, processed_at, remark) VALUES (9663, 9002, 9201, 9591, ?, 700, 'PENDING', NULL, '其他老师未挂账备注')", cm);

        jdbc.update("INSERT css_operation_log (id, teacher_id, student_id, object_type, object_id, action, from_status, to_status, remark, extra, actor_id, source_client) VALUES (9751, 9001, 9101, 'LESSON', 9501, 'LESSON_COMPLETE', 'PENDING', 'COMPLETED', '操作备注原文不应默认返回', '{\"x\":1}', 9001, 'web-admin')");
        jdbc.update("INSERT css_operation_log (id, teacher_id, student_id, object_type, object_id, action, from_status, to_status, remark, extra, actor_id, source_client) VALUES (9752, 9001, 9101, 'BILL', 9601, 'BILL_MARK_PAID', 'UNPAID', 'PAID', '收费操作备注原文', NULL, 9001, 'web-admin')");
        jdbc.update("INSERT css_operation_log (id, teacher_id, student_id, object_type, object_id, action, remark, actor_id, source_client) VALUES (9753, 9002, 9201, 'LESSON', 9591, 'LESSON_CREATE', '其他老师操作备注', 9002, 'web-admin')");
    }

    private void insertStudent(long id, String name, String gender, String grade, String address, String parentName,
                               String parentPhone, String school, String remark, String status) {
        jdbc.update("INSERT css_student (id, name, gender, grade_code, address, parent_name, parent_phone, school, remark, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, name, gender, grade, address, parentName, parentPhone, school, remark, status);
    }

    private void insertCourse(long id, long teacherId, long studentId) {
        jdbc.update("INSERT css_course (id, teacher_id, student_id, subject_id, status, round) VALUES (?, ?, ?, ?, 'ACTIVE', 1)",
                id, teacherId, studentId, SUBJECT);
    }

    private void insertLesson(long id, long teacherId, long studentId, long courseId, String date, Long slotId,
                              String slotName, String start, String end, int planned, String status, Long billId,
                              int pausedPending, String belongMonth) {
        jdbc.update("INSERT css_lesson (id, teacher_id, student_id, course_id, lesson_date, slot_id, slot_name, slot_start, slot_end, "
                        + "planned_minutes, status, bill_id, paused_pending, belong_month) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, teacherId, studentId, courseId, date, slotId, slotName, start, end, planned, status, billId,
                pausedPending, belongMonth);
    }

    private AgentToolContext context(long teacherId, long runId) {
        return AgentToolContext.builder()
                .runId(runId).conversationId(1L).teacherId(teacherId)
                .area(AgentArea.ADMIN).today(LocalDate.now(zone)).now(LocalDateTime.now(zone)).step(1)
                .pageContext(AgentPageContext.empty()).activeCandidates(List.of()).build();
    }

    private ToolOutcome call(String tool, String argsJson) throws Exception {
        return call(TEACHER, 9901L, tool, argsJson);
    }

    private ToolOutcome call(long teacherId, long runId, String tool, String argsJson) throws Exception {
        return executor.execute(context(teacherId, runId),
                new ToolCall(null, "call-" + System.nanoTime(), tool, objectMapper.readTree(argsJson)));
    }

    private JsonNode ok(String tool, String argsJson) throws Exception {
        ToolOutcome outcome = call(tool, argsJson);
        assertTrue(outcome.ok(), () -> tool + " 失败: " + outcome.error());
        assertNotNull(outcome.data());
        return outcome.data();
    }

    private void assertError(String tool, String argsJson, ToolErrorCode expected) throws Exception {
        ToolOutcome outcome = call(tool, argsJson);
        assertFalse(outcome.ok(), tool + " 应该失败");
        assertNotNull(outcome.error());
        assertEquals(expected, outcome.error().code(), tool + " " + outcome.error().message());
    }

    // ------------------------------------------------------------------ students

    @Test
    void studentReadToolsExposeWhitelistedFieldsAndSensitiveOnlyExplicitly() throws Exception {
        // 同名 → 澄清候选，不自动选人
        ToolOutcome search = call("student_search", "{\"name\":\"王小明\"}");
        assertTrue(search.ok());
        assertEquals(2, search.data().get("total").asInt());
        assertEquals(2, search.data().get("list").size());
        assertTrue(search.data().get("clarifyRequired").asBoolean());
        assertNotNull(search.clarify());
        assertEquals("student_search", search.clarify().sourceTool());
        assertEquals(2, search.clarify().candidates().size());
        assertEquals("STUDENT", search.clarify().candidates().get(0).type());
        assertFalse(search.data().toString().contains("13812341234"));
        assertFalse(search.data().toString().contains("内部备注：王小明"));
        assertFalse(search.data().toString().contains("北京市朝阳区"));
        assertTrue(search.data().get("list").get(0).has("hasParentPhone"));

        assertEquals(1, ok("student_search", "{\"gradeCode\":\"SENIOR_1\"}").get("total").asInt());
        assertEquals(1, ok("student_search", "{\"status\":\"PAUSED\"}").get("total").asInt());
        JsonNode none = ok("student_search", "{\"name\":\"不存在\"}");
        assertEquals(0, none.get("total").asInt());
        assertEquals(0, none.get("list").size());
        assertNotNull(call("student_search", "{\"name\":\"不存在\"}").notice(), "无结果必须给出明确的 notice");
        assertError("student_search", "{}", ToolErrorCode.INVALID_ARGUMENTS);

        ToolOutcome detail = call("student_get", "{\"studentId\":9101}");
        assertTrue(detail.ok());
        assertFalse(detail.sensitive());
        JsonNode d = detail.data();
        assertEquals("王小明", d.get("name").asText());
        assertFalse(d.has("parentPhone"));
        assertFalse(d.has("address"));
        assertFalse(d.has("remark"));
        assertTrue(d.get("hasParentPhone").asBoolean());
        assertTrue(d.get("hasRemark").asBoolean());
        assertEquals(10000, d.get("prices").get(0).get("unitPrice").asInt());
        assertTrue(d.has("summary"));

        ToolOutcome contact = call("student_contact_get", "{\"studentId\":9101,\"fields\":[\"PARENT_PHONE\",\"ADDRESS\"]}");
        assertTrue(contact.ok());
        assertTrue(contact.sensitive());
        assertTrue(contact.dataCategories().contains("STUDENT_CONTACT"));
        assertEquals("13812341234", contact.data().get("parentPhone").asText());
        assertEquals("北京市朝阳区建国路88号", contact.data().get("address").asText());

        ToolOutcome remark = call("student_remark_get", "{\"studentId\":9101}");
        assertTrue(remark.ok());
        assertTrue(remark.sensitive());
        assertTrue(remark.dataCategories().contains("STUDENT_REMARK"));
        assertTrue(remark.data().get("remark").asText().startsWith("内部备注"));

        JsonNode courses = ok("student_courses", "{\"studentId\":9101}");
        assertEquals(1, courses.get("total").asInt());
        assertEquals(9300, courses.get("list").get(0).get("subjectId").asInt());
        JsonNode prices = ok("student_prices", "{\"studentId\":9101}");
        assertEquals(10000, prices.get("list").get(0).get("unitPrice").asInt());

        // 操作记录：默认不含备注原文/扩展元数据；显式 includeRemark 才返回敏感片段
        ToolOutcome logs = call("student_operation_logs", "{\"studentId\":9101}");
        assertTrue(logs.ok());
        assertEquals(2, logs.data().get("total").asInt());
        assertFalse(logs.sensitive());
        assertFalse(logs.data().toString().contains("操作备注原文"));
        assertFalse(logs.data().toString().contains("\"extra\""));
        assertFalse(logs.data().get("list").get(0).has("remark"));
        ToolOutcome logsRemark = call("student_operation_logs", "{\"studentId\":9101,\"includeRemark\":true}");
        assertTrue(logsRemark.ok());
        assertTrue(logsRemark.sensitive());
        assertTrue(logsRemark.dataCategories().contains("OPERATION_REMARK"));
        assertTrue(logsRemark.data().toString().contains("操作备注原文"));

        // 分页：size=1 时只返回 1 条，page=2 返回另一条
        JsonNode page1 = ok("student_operation_logs", "{\"studentId\":9101,\"page\":1,\"size\":1}");
        JsonNode page2 = ok("student_operation_logs", "{\"studentId\":9101,\"page\":2,\"size\":1}");
        assertEquals(2, page1.get("total").asInt());
        assertEquals(1, page1.get("list").size());
        assertEquals(1, page2.get("list").size());
        assertFalse(page1.get("list").get(0).get("id").asLong() == page2.get("list").get(0).get("id").asLong());
        assertEquals(1, page1.get("page").asInt());
        assertEquals(1, page1.get("size").asInt());

        // 月度课次汇总（按 lessonDate 归属；不含无日期的顺延待排）
        JsonNode summary = ok("student_lesson_summary", "{\"studentId\":9101,\"month\":\"" + current + "\"}");
        assertEquals(2, summary.get("total").asInt());
        assertEquals(1, summary.get("completedCount").asInt());
        assertEquals(1, summary.get("pendingCount").asInt());
    }

    // ------------------------------------------------------------------ teaching

    @Test
    void teachingReadToolsComputeFromRealServicesAndRespectScope() throws Exception {
        int logCountBefore = jdbc.queryForObject("SELECT COUNT(*) css_operation_log", Integer.class);
        int lessonCountBefore = jdbc.queryForObject("SELECT COUNT(*) css_lesson", Integer.class);
        int billCountBefore = jdbc.queryForObject("SELECT COUNT(*) css_bill", Integer.class);
        JsonNode slots = ok("slot_list", "{}");
        assertEquals(2, slots.get("total").asInt());
        assertEquals("上午", slots.get("list").get(0).get("name").asText());
        assertEquals("08:00", slots.get("list").get(0).get("startTime").asText());
        assertFalse(slots.toString().contains("其他老师时段"));

        JsonNode grid = ok("schedule_grid", "{\"subjectId\":9300,\"month\":\"" + current + "\"}");
        assertEquals("w2工具测试学科", grid.get("subject").get("name").asText());
        // 排课网格口径与月度课次汇总不同：暂停待排/留痕课次不占排课格
        assertEquals(4, grid.get("total").asInt());
        assertTrue(grid.get("days").size() >= 3);
        assertFalse(grid.toString().contains("其他老师时段"));

        ToolOutcome free = call("schedule_free_slots",
                "{\"subjectId\":9300,\"month\":\"" + current + "\",\"slotIds\":[9401],\"limit\":5}");
        assertTrue(free.ok());
        assertTrue(free.truncated());
        assertEquals(5, free.data().get("list").size());
        assertTrue(free.data().get("total").asInt() >= 5);
        // 6 号上午已被 9503 占用
        JsonNode freeDay6 = ok("schedule_free_slots",
                "{\"subjectId\":9300,\"month\":\"" + current + "\",\"dateFrom\":\"" + current.atDay(6)
                        + "\",\"dateTo\":\"" + current.atDay(6) + "\",\"slotIds\":[9401]}");
        assertEquals(0, freeDay6.get("total").asInt());
        assertError("schedule_free_slots", "{\"subjectId\":9300,\"month\":\"" + current
                + "\",\"dateFrom\":\"" + previous.atDay(1) + "\"}", ToolErrorCode.INVALID_ARGUMENTS);
        assertError("schedule_grid", "{\"subjectId\":9300,\"month\":\"2026-13\"}", ToolErrorCode.INVALID_ARGUMENTS);
        assertError("schedule_grid", "{\"month\":\"" + current + "\"}", ToolErrorCode.INVALID_ARGUMENTS);
        assertError("schedule_grid", "{\"subjectId\":9300,\"month\":\"" + current + "\",\"teacherId\":9002}",
                ToolErrorCode.INVALID_ARGUMENTS);

        JsonNode lessons = ok("lesson_list", "{\"month\":\"" + current + "\",\"size\":20}");
        // 默认 liveOnly：不含 LEAVE 等死记录（9506）；includeDead=true 才含
        assertEquals(4, lessons.get("total").asInt());
        assertEquals(4, lessons.get("list").size());
        assertEquals(5, ok("lesson_list", "{\"month\":\"" + current + "\",\"includeDead\":true}").get("total").asInt());
        assertFalse(lessons.toString().contains("其他老师"));
        assertEquals(2, ok("lesson_list", "{\"month\":\"" + current + "\",\"studentId\":9101}").get("total").asInt());
        assertError("lesson_list", "{\"studentId\":9201}", ToolErrorCode.OBJECT_NOT_FOUND);
        assertError("lesson_list", "{\"subjectId\":999999}", ToolErrorCode.OBJECT_NOT_FOUND);

        ToolOutcome lesson = call("lesson_get", "{\"lessonId\":9501}");
        assertTrue(lesson.ok());
        assertEquals("COMPLETED", lesson.data().get("status").asText());
        assertTrue(lesson.data().has("operable"));
        assertTrue(lesson.data().has("hasNote"));
        assertFalse(lesson.data().has("note"));
        assertFalse(lesson.data().toString().contains("课堂表现"));
        assertFalse(lesson.data().toString().contains("操作备注原文"));
        assertError("lesson_get", "{\"lessonId\":9591}", ToolErrorCode.OBJECT_NOT_FOUND);

        ToolOutcome note = call("lesson_note_get", "{\"lessonId\":9501}");
        assertTrue(note.ok());
        assertTrue(note.sensitive());
        assertTrue(note.dataCategories().contains("LESSON_NOTE"));
        String content = note.data().get("content").asText();
        assertTrue(content.codePointCount(0, content.length()) <= 301);
        assertTrue(content.endsWith("…"));
        assertEquals("作业：完成练习册第10页", note.data().get("homework").asText());
        assertEquals("反馈：进步明显", note.data().get("feedback").asText());
        assertError("lesson_note_get", "{\"lessonId\":9591}", ToolErrorCode.OBJECT_NOT_FOUND);

        ToolOutcome lessonLogs = call("lesson_operation_logs", "{\"lessonId\":9501}");
        assertTrue(lessonLogs.ok());
        assertEquals(1, lessonLogs.data().get("total").asInt());
        assertFalse(lessonLogs.data().toString().contains("操作备注原文"));
        assertFalse(lessonLogs.data().get("list").get(0).has("remark"));

        assertEquals(2, ok("today_lessons", "{\"date\":\"" + current.atDay(6) + "\"}").get("total").asInt());

        JsonNode monthSummary = ok("monthly_lesson_summary", "{\"month\":\"" + current + "\"}");
        assertEquals(5, monthSummary.get("total").asInt());
        assertEquals(1, monthSummary.get("completedCount").asInt());
        assertEquals(2, monthSummary.get("pendingCount").asInt());
        assertEquals(1, monthSummary.get("pausedPendingCount").asInt());
        assertEquals(1, monthSummary.get("leaveCount").asInt());
        assertTrue(monthSummary.get("deferredPendingExcluded").asBoolean());

        JsonNode missed = ok("missed_lessons", "{\"month\":\"" + previous + "\"}");
        assertEquals(1, missed.get("total").asInt());
        assertEquals(9511, missed.get("list").get(0).get("lessonId").asInt());

        JsonNode deferred = ok("deferred_pending_lessons", "{}");
        assertEquals(1, deferred.get("total").asInt());
        assertEquals(9504, deferred.get("list").get(0).get("id").asInt());

        // 只读工具不写业务表，也不追加操作日志（仅写 agent_tool_call 审计）
        assertEquals(logCountBefore, jdbc.queryForObject("SELECT COUNT(*) css_operation_log", Integer.class));
        assertEquals(lessonCountBefore, jdbc.queryForObject("SELECT COUNT(*) css_lesson", Integer.class));
        assertEquals(billCountBefore, jdbc.queryForObject("SELECT COUNT(*) css_bill", Integer.class));
    }

    // ------------------------------------------------------------------ finance

    @Test
    void financeReadToolsUseStoredAmountsAndHideRawRemarks() throws Exception {
        JsonNode bills = ok("bill_list", "{\"month\":\"" + current + "\"}");
        assertEquals(2, bills.get("total").asInt());
        assertFalse(bills.toString().contains("收费单备注原文"));
        JsonNode unpaid = ok("bill_list", "{\"month\":\"" + current + "\",\"status\":\"UNPAID\"}");
        assertEquals(1, unpaid.get("total").asInt());
        assertEquals(27500, unpaid.get("list").get(0).get("totalAmount").asInt());
        assertEquals(2, unpaid.get("list").get(0).get("items").size());
        assertEquals(2500, unpaid.get("list").get(0).get("deductionTotal").asInt());
        assertError("bill_list", "{\"studentId\":9201}", ToolErrorCode.OBJECT_NOT_FOUND);

        JsonNode bill = ok("bill_get", "{\"billId\":9601}");
        assertEquals(27500, bill.get("totalAmount").asInt());
        assertEquals("UNPAID", bill.get("status").asText());
        assertEquals(2, bill.get("items").size());
        assertEquals(1, bill.get("deductions").size());
        assertEquals(2500, bill.get("deductions").get(0).get("deductionAmount").asInt());
        assertTrue(bill.has("operationLogs"));
        assertFalse(bill.toString().contains("收费单备注原文"));
        assertFalse(bill.toString().contains("收费操作备注原文"));
        assertError("bill_get", "{\"billId\":9691}", ToolErrorCode.OBJECT_NOT_FOUND);
        assertError("bill_get", "{}", ToolErrorCode.INVALID_ARGUMENTS);

        JsonNode refunds = ok("refund_list", "{}");
        assertEquals(2, refunds.get("total").asInt());
        assertFalse(refunds.toString().contains("退费备注原文"));
        JsonNode pendingRefund = ok("refund_list", "{\"status\":\"PENDING_REFUND\"}");
        assertEquals(1, pendingRefund.get("total").asInt());
        JsonNode refund = ok("refund_get", "{\"refundId\":9651}");
        assertEquals(3000, refund.get("totalAmount").asInt());
        assertEquals(1, refund.get("items").size());
        assertFalse(refund.toString().contains("退费备注原文"));
        assertError("refund_get", "{\"refundId\":9692}", ToolErrorCode.OBJECT_NOT_FOUND);

        JsonNode pendings = ok("refund_pending_list", "{}");
        assertEquals(2, pendings.get("total").asInt());
        assertFalse(pendings.toString().contains("未挂账备注原文"));
        JsonNode pendingOne = ok("refund_pending_list", "{\"status\":\"PENDING\"}");
        assertEquals(1, pendingOne.get("total").asInt());
        assertEquals(1500, pendingOne.get("list").get(0).get("amount").asInt());

        JsonNode summary = ok("finance_summary", "{\"month\":\"" + previous + "\"}");
        assertEquals(previous.toString(), summary.get("month").asText());
        assertEquals(8000, summary.get("actualIncome").asInt());
        assertEquals(0, ok("finance_summary", "{\"month\":\"" + current + "\"}").get("actualIncome").asInt());

        JsonNode overview = ok("workbench_overview", "{\"date\":\"" + current.atDay(6) + "\",\"month\":\"" + current + "\"}");
        assertEquals(2, overview.get("todayLessons").size());
        assertEquals(1, overview.get("todos").size());
        assertFalse(overview.toString().contains("未挂账备注原文"));
        assertTrue(overview.has("stats"));
    }

    // ------------------------------------------------------------------ isolation / audit

    @Test
    void crossTeacherAccessIsNotFoundAndAuditNeverStoresRawArgumentsOrSensitiveText() throws Exception {
        assertError("student_get", "{\"studentId\":9201}", ToolErrorCode.OBJECT_NOT_FOUND);
        assertError("student_contact_get", "{\"studentId\":9201,\"fields\":[\"PARENT_PHONE\"]}", ToolErrorCode.OBJECT_NOT_FOUND);
        assertError("student_courses", "{\"studentId\":9201}", ToolErrorCode.OBJECT_NOT_FOUND);
        assertError("student_remark_get", "{\"studentId\":9201}", ToolErrorCode.OBJECT_NOT_FOUND);
        assertError("student_operation_logs", "{\"studentId\":9201}", ToolErrorCode.OBJECT_NOT_FOUND);
        assertError("student_lesson_summary", "{\"studentId\":9201}", ToolErrorCode.OBJECT_NOT_FOUND);
        assertError("lesson_get", "{\"lessonId\":9591}", ToolErrorCode.OBJECT_NOT_FOUND);
        assertError("lesson_note_get", "{\"lessonId\":9591}", ToolErrorCode.OBJECT_NOT_FOUND);
        assertError("lesson_operation_logs", "{\"lessonId\":9591}", ToolErrorCode.OBJECT_NOT_FOUND);
        assertError("bill_get", "{\"billId\":9691}", ToolErrorCode.OBJECT_NOT_FOUND);
        assertError("refund_get", "{\"refundId\":9692}", ToolErrorCode.OBJECT_NOT_FOUND);

        // 另一位老师也不能读 9001 的数据
        ToolOutcome other = call(OTHER_TEACHER, 9901L, "student_contact_get",
                "{\"studentId\":9101,\"fields\":[\"PARENT_PHONE\"]}");
        assertFalse(other.ok());
        assertEquals(ToolErrorCode.OBJECT_NOT_FOUND, other.error().code());
        ToolOutcome otherLesson = call(OTHER_TEACHER, 9901L, "lesson_get", "{\"lessonId\":9501}");
        assertEquals(ToolErrorCode.OBJECT_NOT_FOUND, otherLesson.error().code());

        // 审计：成功调用只留 digest/对象 ID/数据类别，绝不存原文
        jdbc.update("DELETE FROM css_agent_tool_call WHERE run_id = 9901");
        ToolOutcome sensitive = call("student_contact_get", "{\"studentId\":9101,\"fields\":[\"PARENT_PHONE\",\"ADDRESS\"]}");
        assertTrue(sensitive.ok());
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT tool_name, tool_type, tool_group, status, arguments_digest, object_ids_json, data_categories, error_code, duration_ms, finished_at FROM css_agent_tool_call WHERE run_id = 9901 ORDER BY id DESC LIMIT 1");
        assertEquals("student_contact_get", row.get("tool_name"));
        assertEquals("READ_ONLY", row.get("tool_type"));
        assertEquals("STUDENT", row.get("tool_group"));
        assertEquals("SUCCEEDED", row.get("status"));
        assertEquals(64, String.valueOf(row.get("arguments_digest")).length());
        assertTrue(String.valueOf(row.get("data_categories")).contains("STUDENT_CONTACT"));
        assertTrue(String.valueOf(row.get("object_ids_json")).contains("9101"));
        assertNotNull(row.get("duration_ms"));
        assertNotNull(row.get("finished_at"));
        assertFalse(String.valueOf(row).contains("13812341234"));
        assertFalse(String.valueOf(row).contains("北京市朝阳区"));

        // 参数非法（未知字段 teacherId）→ INVALID_ARGUMENTS 且无敏感内容
        assertError("student_get", "{\"studentId\":9101,\"teacherId\":9002}", ToolErrorCode.INVALID_ARGUMENTS);
        Map<String, Object> failedRow = jdbc.queryForMap(
                "SELECT status, error_code, tool_name, data_categories FROM css_agent_tool_call WHERE run_id = 9901 ORDER BY id DESC LIMIT 1");
        assertEquals("FAILED", failedRow.get("status"));
        assertEquals("INVALID_ARGUMENTS", failedRow.get("error_code"));
        assertEquals("student_get", failedRow.get("tool_name"));

        // 未知工具不审计、不执行
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM css_agent_tool_call WHERE run_id = 9999", Integer.class);
        ToolOutcome unknown = call(TEACHER, 9999L, "no_such_tool", "{}");
        assertFalse(unknown.ok());
        assertEquals(ToolErrorCode.UNKNOWN_TOOL, unknown.error().code());
        int after = jdbc.queryForObject("SELECT COUNT(*) FROM css_agent_tool_call WHERE run_id = 9999", Integer.class);
        assertEquals(before, after);

        // 注册表已包含只读工具，且 PREPARE/GUIDE 之外的 READ_ONLY 均通过 schema 校验
        assertTrue(registry.names().contains("student_search"));
        assertTrue(registry.names().contains("bill_get"));
        // 本 lane 的只读工具：学生 8 + 教学 11 + 账务 7 = 26，全部通过注册表 schema 校验
        assertTrue(registry.byType(AgentArea.ADMIN, ToolType.READ_ONLY).size() >= 26);
    }
}
