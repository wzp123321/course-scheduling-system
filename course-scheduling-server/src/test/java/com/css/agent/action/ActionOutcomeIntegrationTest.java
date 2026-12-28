package com.css.agent.action;

import com.css.agent.action.payload.LessonPartialPayload;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentRun;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.policy.AgentArea;
import com.css.agent.support.AgentTestDataCleaner;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.ToolOutcome;
import com.css.agent.vo.AgentActionVO;
import com.css.agent.vo.AgentActionResultVO;
import com.css.common.enums.SourceClient;
import com.css.common.security.LoginTeacher;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.common.web.ErrorCode;
import com.css.lesson.dto.LessonPartialRequest;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.service.LessonService;
import com.css.schedule.vo.ScheduleSaveResultVO;
import com.css.slot.entity.Slot;
import com.css.slot.mapper.SlotMapper;
import com.css.student.dto.PriceItemRequest;
import com.css.student.dto.StudentCreateRequest;
import com.css.student.service.StudentService;
import com.css.student.vo.StudentDetailVO;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.boot.test.mock.mockito.SpyBean;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

/**
 * 任务 6.1/6.2 动作层结果语义：排课部分成功进入 PARTIAL 并可重放；业务瞬时异常整事务回滚且保持
 * PROPOSED 可重试。全部走真实 provider → AgentActionConfirmService → AgentActionExecutionTxService。
 */
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/course_scheduling_test_w2_actions_outcome?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true",
        "app.agent.enabled=true",
        "app.agent.base-url=https://api.example.com/v1",
        "app.agent.api-key=sk-w2-actions-test-fake",
        "app.agent.model=fake-model",
        "app.agent.allowed-base-urls=https://api.example.com/v1",
        "app.agent.retry-backoff-ms=0",
        "app.agent.heartbeat-ms=60000"
})
class ActionOutcomeIntegrationTest extends AbstractApiTest {

    private static final long TEACHER = 980021L;
    private static final String PHONE = "13800098021";

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private AgentConversationMapper conversationMapper;
    @Autowired
    private AgentRunMapper runMapper;
    @Autowired
    private AgentTestDataCleaner cleaner;
    @Autowired
    private PrepareActionToolProvider prepareToolProvider;
    @Autowired
    private AgentActionConfirmService confirmService;
    @Autowired
    private AgentActionService actionService;
    @Autowired
    private StudentService studentService;
    @SpyBean
    private LessonService lessonService;
    @Autowired
    private SlotMapper slotMapper;
    @Autowired
    private LessonMapper lessonMapper;

    private Long subjectId;
    private ContextIds adminCtx;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city) VALUES (?, ?, 'x', '动作结果测试教师', '')",
                TEACHER, PHONE);
        cleaner.cleanByTeacher(TEACHER);
        subjectId = jdbcTemplate.queryForObject("SELECT id FROM css_subject WHERE enabled = 1 ORDER BY id LIMIT 1", Long.class);
        assertNotNull(subjectId);
        adminCtx = createContext("admin", "动作结果测试");
    }

    @AfterEach
    void tearDown() {
        reset(lessonService);
        cleaner.cleanByTeacher(TEACHER);
    }

    @Test
    void scheduleSavePartialWritesOnlySuccessfulItemReturnsPartialAndReplayDoesNotWriteAgain() throws Exception {
        LocalDate today = DateTimeUtil.today();
        YearMonth month = YearMonth.from(today).plusMonths(1);
        String monthText = MonthUtil.format(month);
        LocalDate conflictDate = month.atDay(10);
        LocalDate savedDate = month.atDay(11);
        Slot morning = createSlot("上午", LocalTime.of(9, 0), LocalTime.of(11, 0), 1);
        Slot afternoon = createSlot("下午", LocalTime.of(14, 0), LocalTime.of(16, 0), 2);
        StudentDetailVO savedStudent = createStudent("动作排课可保存生");
        StudentDetailVO occupantStudent = createStudent("动作排课占位生");
        Lesson occupant = newLesson(occupantStudent.id(), conflictDate, morning, "PENDING");

        ObjectNode args = objectMapper.createObjectNode();
        args.put("subjectId", subjectId);
        args.put("month", monthText);
        ArrayNode changes = args.putArray("changes");
        ObjectNode conflict = changes.addObject();
        conflict.put("clientId", "c1");
        conflict.put("type", "ADD");
        conflict.put("studentId", savedStudent.id());
        conflict.put("date", conflictDate.toString());
        conflict.put("slotId", morning.getId());
        ObjectNode succeed = changes.addObject();
        succeed.put("clientId", "c2");
        succeed.put("type", "ADD");
        succeed.put("studentId", savedStudent.id());
        succeed.put("date", savedDate.toString());
        succeed.put("slotId", afternoon.getId());

        Prepared ready = prepare("prepare_schedule_save", ctx(AgentArea.ADMIN, adminCtx), args);
        assertEquals("PROPOSED", ready.vo().getStatus());
        assertEquals("EXECUTABLE", ready.vo().getMode());
        int lessonLogsBefore = count("SELECT COUNT(*) FROM css_operation_log "
                + "WHERE teacher_id = ? AND object_type = 'LESSON' AND action = 'LESSON_CREATE'", TEACHER);

        AgentActionConfirmOutcome outcome = confirm(ready);
        assertTrue(outcome.isSuccess(), String.valueOf(outcome.getMessage()));
        AgentActionVO action = outcome.getAction();
        assertEquals("PARTIAL", action.getStatus());
        assertNotNull(action.getResult());
        AgentActionResultVO result = action.getResult();
        assertEquals("已保存 1 项变更，另有 1 项冲突未保存", result.getSummary());
        ScheduleSaveResultVO schedule = result.getSchedule();
        assertNotNull(schedule);
        assertEquals(1, schedule.saved().size());
        assertEquals("c2", schedule.saved().get(0).clientId());
        assertEquals("ADD", schedule.saved().get(0).type());
        long newLessonId = schedule.saved().get(0).lessonId();
        assertEquals(1, schedule.conflicts().size());
        assertEquals("c1", schedule.conflicts().get(0).clientId());
        assertEquals("CELL_OCCUPIED", schedule.conflicts().get(0).reason());
        assertEquals(monthText, result.getFields().stream()
                .filter(f -> "账单重算月份".equals(f.getLabel())).findFirst().orElseThrow().getValue());

        Lesson created = lessonMapper.selectById(newLessonId);
        assertNotNull(created);
        assertEquals("PENDING", created.getStatus());
        assertEquals(savedDate, created.getLessonDate());
        assertEquals(afternoon.getId(), created.getSlotId());
        assertEquals(occupant.getId(), jdbcTemplate.queryForObject(
                "SELECT id FROM css_lesson WHERE teacher_id = ? AND lesson_date = ? AND slot_id = ?",
                Long.class, TEACHER, conflictDate, morning.getId()));
        assertEquals(0, count("SELECT COUNT(*) FROM css_lesson WHERE teacher_id = ? AND student_id = ? "
                + "AND lesson_date = ? AND slot_id = ?", TEACHER, savedStudent.id(), conflictDate, morning.getId()));
        assertEquals(occupant.getId(), lessonMapper.selectById(occupant.getId()).getId());
        assertEquals("PENDING", lessonMapper.selectById(occupant.getId()).getStatus());

        assertEquals(lessonLogsBefore + 1, count("SELECT COUNT(*) FROM css_operation_log "
                + "WHERE teacher_id = ? AND object_type = 'LESSON' AND action = 'LESSON_CREATE'", TEACHER));
        assertEquals(1, count("SELECT COUNT(*) FROM css_operation_log WHERE teacher_id = ? AND object_type = 'LESSON' "
                        + "AND object_id = ? AND action = 'LESSON_CREATE' AND to_status = 'PENDING' "
                        + "AND source_client = 'web-admin' AND actor_id = ?",
                TEACHER, newLessonId, TEACHER));
        assertEquals(1, messageCount("ACTION_RESULT", ready.id()));
        assertEquals(result.getSummary(), jdbcTemplate.queryForObject(
                "SELECT content FROM css_agent_message WHERE role = 'ACTION_RESULT' AND action_id = ?",
                String.class, ready.id()));
        assertEquals("PARTIAL", jdbcTemplate.queryForObject(
                "SELECT JSON_UNQUOTE(JSON_EXTRACT(meta_json, '$.status')) FROM css_agent_message "
                        + "WHERE role = 'ACTION_RESULT' AND action_id = ?", String.class, ready.id()));

        // PARTIAL 是终态：重复确认不重复写课次、日志或结果消息。
        AgentActionConfirmOutcome again = confirm(ready);
        assertTrue(again.isSuccess());
        assertEquals("PARTIAL", again.getAction().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM css_lesson WHERE teacher_id = ? AND lesson_date = ? AND slot_id = ?",
                TEACHER, savedDate, afternoon.getId()));
        assertEquals(lessonLogsBefore + 1, count("SELECT COUNT(*) FROM css_operation_log "
                + "WHERE teacher_id = ? AND object_type = 'LESSON' AND action = 'LESSON_CREATE'", TEACHER));
        assertEquals(1, messageCount("ACTION_RESULT", ready.id()));
    }

    @Test
    void transientRuntimeExceptionRollsBackBusinessWriteAndLogThenRetrySucceedsExactlyOnce() throws Exception {
        ContextIds workbenchCtx = createContext("workbench", "动作瞬时异常回滚");
        Slot morning = createSlot("上午", LocalTime.of(9, 0), LocalTime.of(11, 0), 1);
        StudentDetailVO student = createStudent("动作瞬时回滚生");
        Lesson lesson = newLesson(student.id(), DateTimeUtil.today(), morning, "PENDING");
        JsonNode args = objectMapper.readTree("{\"lessonId\":" + lesson.getId()
                + ",\"actualMinutes\":90,\"remark\":\"瞬时异常重试\"}");
        Prepared ready = prepare("prepare_lesson_partial", ctx(AgentArea.WORKBENCH, workbenchCtx), args);
        assertEquals("PROPOSED", ready.vo().getStatus());
        assertEquals("EXECUTABLE", ready.vo().getMode());

        int logsBefore = count("SELECT COUNT(*) FROM css_operation_log WHERE teacher_id = ?", TEACHER);
        AtomicBoolean failOnce = new AtomicBoolean(true);
        try {
            doAnswer(invocation -> {
                Object businessResult = invocation.callRealMethod();
                if (failOnce.compareAndSet(true, false)) {
                    // 真实 partial 已在同一 confirm 事务内写入课次与 operation_log；随后模拟瞬时异常。
                    throw new IllegalStateException("simulated transient after partial business write");
                }
                return businessResult;
            }).when(lessonService).partial(anyLong(), any(SourceClient.class), anyLong(), any(LessonPartialRequest.class));

            AgentActionConfirmOutcome failed = confirm(ready);
            assertFalse(failed.isSuccess());
            assertEquals(ErrorCode.AGENT_EXECUTION_RETRYABLE, failed.getErrorCode());
            AgentActionVO afterFailure = actionService.getOwnedVO(TEACHER, ready.id());
            assertEquals("PROPOSED", afterFailure.getStatus());
            assertNull(afterFailure.getResult());
            assertNull(afterFailure.getConfirmedAt());
            assertNull(afterFailure.getExecutedAt());

            Lesson rolledBack = lessonMapper.selectById(lesson.getId());
            assertEquals("PENDING", rolledBack.getStatus());
            assertNull(rolledBack.getActualMinutes());
            assertEquals(0, rolledBack.getShortMinutes());
            assertNull(rolledBack.getDeductionState());
            assertEquals(0, rolledBack.getDeductionAmount());
            assertEquals(logsBefore, count("SELECT COUNT(*) FROM css_operation_log WHERE teacher_id = ?", TEACHER));
            assertEquals(0, messageCount("ACTION_RESULT", ready.id()));

            // 瞬时故障恢复：同一动作确认成功，业务写入/日志/结果消息各恰好一次。
            AgentActionConfirmOutcome succeeded = confirm(ready);
            assertTrue(succeeded.isSuccess(), String.valueOf(succeeded.getMessage()));
            assertEquals("SUCCEEDED", succeeded.getAction().getStatus());
            assertNotNull(succeeded.getAction().getResult());
            Lesson done = lessonMapper.selectById(lesson.getId());
            assertEquals("PARTIAL", done.getStatus());
            assertEquals(90, done.getActualMinutes());
            assertEquals(30, done.getShortMinutes());
            assertEquals("PENDING", done.getDeductionState());
            assertEquals(3000, done.getDeductionAmount());
            assertEquals(logsBefore + 1, count("SELECT COUNT(*) FROM css_operation_log WHERE teacher_id = ?", TEACHER));
            assertEquals(1, count("SELECT COUNT(*) FROM css_operation_log WHERE teacher_id = ? AND object_type = 'LESSON' "
                            + "AND object_id = ? AND action = 'LESSON_PARTIAL' AND to_status = 'PARTIAL' "
                            + "AND source_client = 'web-workbench' AND actor_id = ?",
                    TEACHER, lesson.getId(), TEACHER));
            assertEquals(1, messageCount("ACTION_RESULT", ready.id()));
            assertEquals(1, count("SELECT COUNT(*) FROM css_agent_message WHERE teacher_id = ? "
                    + "AND role = 'ACTION_RESULT' AND action_id = ?", TEACHER, ready.id()));

            AgentActionConfirmOutcome again = confirm(ready);
            assertTrue(again.isSuccess());
            assertEquals("SUCCEEDED", again.getAction().getStatus());
            assertEquals(logsBefore + 1, count("SELECT COUNT(*) FROM css_operation_log WHERE teacher_id = ?", TEACHER));
            assertEquals(1, messageCount("ACTION_RESULT", ready.id()));
            assertEquals(90, lessonMapper.selectById(lesson.getId()).getActualMinutes());
        } finally {
            reset(lessonService);
        }
    }

    private StudentDetailVO createStudent(String name) {
        return studentService.create(TEACHER, new StudentCreateRequest(name, "FEMALE", "PRIMARY_4", "地址", "家长",
                "13900004444", "测试学校", "原备注",
                List.of(new PriceItemRequest(subjectId, 12000))));
    }

    private Slot createSlot(String name, LocalTime start, LocalTime end, int sortOrder) {
        Slot slot = new Slot();
        slot.setTeacherId(TEACHER);
        slot.setName(name);
        slot.setStartTime(start);
        slot.setEndTime(end);
        slot.setSortOrder(sortOrder);
        slotMapper.insert(slot);
        return slot;
    }

    private Lesson newLesson(Long studentId, LocalDate date, Slot slot, String status) {
        Long courseId = jdbcTemplate.queryForObject("SELECT id FROM css_course WHERE teacher_id = ? AND student_id = ? "
                        + "AND subject_id = ? AND status = 'ACTIVE' ORDER BY id LIMIT 1",
                Long.class, TEACHER, studentId, subjectId);
        assertNotNull(courseId);
        Lesson lesson = new Lesson();
        lesson.setTeacherId(TEACHER);
        lesson.setStudentId(studentId);
        lesson.setCourseId(courseId);
        lesson.setLessonDate(date);
        lesson.setSlotId(slot.getId());
        lesson.setSlotName(slot.getName());
        lesson.setSlotStart(slot.getStartTime());
        lesson.setSlotEnd(slot.getEndTime());
        lesson.setPlannedMinutes((int) java.time.Duration.between(slot.getStartTime(), slot.getEndTime()).toMinutes());
        lesson.setActualMinutes(null);
        lesson.setShortMinutes(0);
        lesson.setStatus(status);
        lesson.setBillId(null);
        lesson.setOriginType("NEW");
        lesson.setOriginLessonId(null);
        lesson.setPausedPending(false);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        lesson.setBelongMonth(MonthUtil.format(YearMonth.from(date)));
        lesson.setRemark("");
        lessonMapper.insert(lesson);
        return lesson;
    }

    private AgentToolContext ctx(AgentArea area, ContextIds ids) {
        return AgentToolContext.builder().runId(ids.runId()).conversationId(ids.conversationId())
                .teacherId(TEACHER).area(area).today(DateTimeUtil.today()).now(DateTimeUtil.now()).build();
    }

    private Prepared prepare(String toolName, AgentToolContext ctx, JsonNode args) {
        AgentTool tool = prepareToolProvider.tools().stream()
                .filter(t -> t.name().equals(toolName)).findFirst().orElseThrow();
        ToolOutcome outcome = tool.handler().apply(ctx, args);
        assertTrue(outcome.ok(), "prepare failed: " + outcome.error());
        JsonNode data = outcome.data();
        assertTrue(data.path("id").asLong() > 0);
        return new Prepared(data.path("id").asLong(), data.path("revision").asText(),
                objectMapper.convertValue(data, AgentActionVO.class));
    }

    private AgentActionConfirmOutcome confirm(Prepared prepared) {
        return confirmService.confirm(new LoginTeacher(TEACHER, PHONE), SourceClient.WEB_ADMIN,
                prepared.id(), prepared.revision());
    }

    private ContextIds createContext(String area, String title) {
        AgentConversation conversation = new AgentConversation();
        conversation.setTeacherId(TEACHER);
        conversation.setArea(area);
        conversation.setTitle(title);
        conversationMapper.insert(conversation);
        AgentRun run = new AgentRun();
        run.setConversationId(conversation.getId());
        run.setTeacherId(TEACHER);
        run.setArea(area);
        run.setStatus("WAITING_CONFIRMATION");
        run.setClientRequestId("w2-actions-outcome-" + UUID.randomUUID());
        run.setModel("test-model");
        run.setPromptVersion("test-prompt");
        run.setToolSchemaVersion("teacher-tools-v1");
        runMapper.insert(run);
        return new ContextIds(conversation.getId(), run.getId());
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private int messageCount(String role, long actionId) {
        return count("SELECT COUNT(*) FROM css_agent_message WHERE role = ? AND action_id = ?", role, actionId);
    }

    private record Prepared(long id, String revision, AgentActionVO vo) {
    }

    private record ContextIds(long conversationId, long runId) {
    }
}
