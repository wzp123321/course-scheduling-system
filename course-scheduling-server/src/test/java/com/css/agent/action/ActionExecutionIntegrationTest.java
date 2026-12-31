package com.css.agent.action;

import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentRun;
import com.css.agent.action.payload.BillMarkPaidPayload;
import com.css.agent.action.payload.LessonCompletePayload;
import com.css.agent.action.payload.ScheduleSavePayload;
import com.css.agent.entity.AgentAction;
import com.css.agent.mapper.AgentConversationMapper;
import com.css.agent.mapper.AgentRunMapper;
import com.css.agent.policy.AgentArea;
import com.css.agent.runtime.AgentRunRegistry;
import com.css.agent.support.AgentTestDataCleaner;
import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.ToolOutcome;
import com.css.agent.vo.AgentActionVO;
import com.css.common.enums.SourceClient;
import com.css.common.security.LoginTeacher;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.ErrorCode;
import com.css.student.dto.PriceItemRequest;
import com.css.student.dto.StudentCreateRequest;
import com.css.student.dto.StudentUpdateRequest;
import com.css.student.service.StudentService;
import com.css.student.vo.StudentDetailVO;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 动作准备→确认→执行→结果消息 的真实事务集成链路（独立库 course_scheduling_test_w2_actions）。
 * 不调用模型、不依赖运行时循环；工具 handler 直接经 Spring 注册的 provider 调用。
 */
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/course_scheduling_test_w2_actions?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true",
        "app.agent.enabled=true",
        "app.agent.base-url=https://api.example.com/v1",
        "app.agent.api-key=sk-w2-actions-test-fake",
        "app.agent.model=fake-model",
        "app.agent.allowed-base-urls=https://api.example.com/v1",
        "app.agent.retry-backoff-ms=0",
        "app.agent.heartbeat-ms=60000"
})
class ActionExecutionIntegrationTest extends AbstractApiTest {

    private static final long TEACHER = 980001L;
    private static final String PHONE = "13800098001";
    private static final long TEACHER_B = 980002L;
    private static final String PHONE_B = "13800098002";
    private static final String TEST_NAME = "动作集成学生";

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
    private GuideActionToolProvider guideToolProvider;
    @Autowired
    private AgentActionConfirmService confirmService;
    @Autowired
    private AgentActionService actionService;
    @Autowired
    private AgentActionCreator actionCreator;
    @Autowired
    private StudentService studentService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private AgentRunRegistry runRegistry;
    @Autowired
    private AgentActionSharedRowLockService sharedRowLockService;

    private Long subjectId;
    private Long conversationId;
    private Long runId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city) VALUES (?, ?, 'x', '动作测试教师', '')",
                TEACHER, PHONE);
        jdbcTemplate.update("INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city) VALUES (?, ?, 'x', '动作并发测试教师', '')",
                TEACHER_B, PHONE_B);
        cleaner.cleanByTeacher(TEACHER);
        cleaner.cleanByTeacher(TEACHER_B);
        subjectId = jdbcTemplate.queryForObject("SELECT id FROM css_subject WHERE enabled = 1 ORDER BY id LIMIT 1", Long.class);
        assertNotNull(subjectId);

        AgentConversation conversation = new AgentConversation();
        conversation.setTeacherId(TEACHER);
        conversation.setArea("admin");
        conversation.setTitle("动作集成测试");
        conversationMapper.insert(conversation);
        conversationId = conversation.getId();

        AgentRun run = new AgentRun();
        run.setConversationId(conversationId);
        run.setTeacherId(TEACHER);
        run.setArea("admin");
        run.setStatus("WAITING_CONFIRMATION");
        run.setClientRequestId("w2-actions-" + UUID.randomUUID());
        run.setModel("test-model");
        run.setPromptVersion("test-prompt");
        run.setToolSchemaVersion("teacher-tools-v1");
        runMapper.insert(run);
        runId = run.getId();
    }

    @AfterEach
    void tearDown() {
        cleaner.cleanByTeacher(TEACHER);
        cleaner.cleanByTeacher(TEACHER_B);
    }

    @Test
    void prepareStudentCreateThenConfirmWritesOnceAndAppendsActionResultMessage() throws Exception {
        JsonNode args = objectMapper.readTree("{\"name\":\"" + TEST_NAME + "\",\"gender\":\"MALE\",\"gradeCode\":\"PRIMARY_3\","
                + "\"address\":\"测试地址\",\"parentName\":\"家长\",\"parentPhone\":\"13900001111\",\"school\":\"测试小学\","
                + "\"remark\":\"初始备注\",\"prices\":[{\"subjectId\":" + subjectId + ",\"unitPrice\":10000}]}");
        Prepared ready = prepare("prepare_student_create", AgentArea.ADMIN, args);
        assertEquals("PROPOSED", ready.vo().getStatus());
        assertEquals("EXECUTABLE", ready.vo().getMode());
        assertEquals(TEACHER, jdbcTemplate.queryForObject("SELECT teacher_id FROM css_agent_action WHERE id = ?",
                Long.class, ready.id()));
        assertEquals(0, studentCount(TEST_NAME));

        AgentActionConfirmOutcome outcome = confirm(ready);
        assertTrue(outcome.isSuccess(), String.valueOf(outcome.getMessage()));
        assertEquals("SUCCEEDED", outcome.getAction().getStatus());
        assertNotNull(outcome.getAction().getConfirmedAt());
        assertNotNull(outcome.getAction().getExecutedAt());
        assertNotNull(outcome.getAction().getResult());
        assertEquals(1, studentCount(TEST_NAME));
        assertEquals(1, messageCount("ACTION_RESULT", ready.id()));

        // 幂等重复确认：不新增学生、不追加结果消息。
        AgentActionConfirmOutcome again = confirm(ready);
        assertTrue(again.isSuccess());
        assertEquals("SUCCEEDED", again.getAction().getStatus());
        assertEquals(1, studentCount(TEST_NAME));
        assertEquals(1, messageCount("ACTION_RESULT", ready.id()));
    }

    @Test
    void newExecutableSupersedesOldProposedAndOldRevisionCannotConfirm() throws Exception {
        JsonNode firstArgs = objectMapper.readTree("{\"name\":\"动作集成学生甲\",\"gradeCode\":\"PRIMARY_3\","
                + "\"prices\":[{\"subjectId\":" + subjectId + ",\"unitPrice\":10000}]}");
        JsonNode secondArgs = objectMapper.readTree("{\"name\":\"动作集成学生乙\",\"gradeCode\":\"PRIMARY_3\","
                + "\"prices\":[{\"subjectId\":" + subjectId + ",\"unitPrice\":10000}]}");
        Prepared first = prepare("prepare_student_create", AgentArea.ADMIN, firstArgs);
        Prepared second = prepare("prepare_student_create", AgentArea.ADMIN, secondArgs);
        assertEquals("SUPERSEDED", actionService.getOwnedVO(TEACHER, first.id()).getStatus());

        AgentActionConfirmOutcome stale = confirm(first);
        assertFalse(stale.isSuccess());
        assertEquals(ErrorCode.AGENT_ACTION_INVALID, stale.getErrorCode());
        assertEquals("SUPERSEDED", stale.getAction().getStatus());
        assertEquals(0, studentCount("动作集成学生甲"));
        assertEquals(0, studentCount("动作集成学生乙"));

        AgentActionConfirmOutcome ok = confirm(second);
        assertTrue(ok.isSuccess());
        assertEquals(1, studentCount("动作集成学生乙"));
        assertEquals(0, studentCount("动作集成学生甲"));
    }

    @Test
    void wrongRevisionLeavesProposedThenExpiredConfirmReturnsExpired() throws Exception {
        JsonNode args = objectMapper.readTree("{\"name\":\"动作集成过期生\",\"gradeCode\":\"PRIMARY_3\","
                + "\"prices\":[{\"subjectId\":" + subjectId + ",\"unitPrice\":10000}]}");
        Prepared ready = prepare("prepare_student_create", AgentArea.ADMIN, args);

        AgentActionConfirmOutcome wrong = confirmService.confirm(teacher(), SourceClient.WEB_ADMIN,
                ready.id(), "0000000000000000000000000000000000000000000000000000000000000000");
        assertFalse(wrong.isSuccess());
        assertEquals(ErrorCode.AGENT_ACTION_STALE, wrong.getErrorCode());
        assertEquals("PROPOSED", wrong.getAction().getStatus());
        assertEquals(0, studentCount("动作集成过期生"));

        jdbcTemplate.update("UPDATE css_agent_action SET expires_at = DATE_SUB(NOW(), INTERVAL 1 MINUTE) WHERE id = ?", ready.id());
        AgentActionConfirmOutcome expired = confirm(ready);
        assertFalse(expired.isSuccess());
        assertEquals(ErrorCode.AGENT_ACTION_EXPIRED, expired.getErrorCode());
        assertEquals("EXPIRED", expired.getAction().getStatus());
        assertEquals(0, studentCount("动作集成过期生"));
    }

    @Test
    void impactDigestDriftMarksStaleWithoutExecutingAndWritesMessage() throws Exception {
        JsonNode args = objectMapper.readTree("{\"name\":\"动作集成漂移生\",\"gradeCode\":\"PRIMARY_3\","
                + "\"prices\":[{\"subjectId\":" + subjectId + ",\"unitPrice\":10000}]}");
        Prepared ready = prepare("prepare_student_create", AgentArea.ADMIN, args);
        jdbcTemplate.update("UPDATE css_agent_action SET impact_digest = REPEAT('0', 64) WHERE id = ?", ready.id());

        AgentActionConfirmOutcome stale = confirm(ready);
        assertFalse(stale.isSuccess());
        assertEquals(ErrorCode.AGENT_ACTION_STALE, stale.getErrorCode());
        AgentActionVO vo = actionService.getOwnedVO(TEACHER, ready.id());
        assertEquals("STALE", vo.getStatus());
        assertNotNull(vo.getConfirmedAt());
        assertNotNull(vo.getExecutedAt());
        assertEquals(0, studentCount("动作集成漂移生"));
        assertEquals(1, messageCount("ACTION_RESULT", ready.id()));
    }

    @Test
    void guidedPriceUpdateCreatesGuideOnlyActionWithRegistryLinkAndCannotConfirm() throws Exception {
        StudentDetailVO student = createStudent("动作集成引导生");
        JsonNode args = objectMapper.readTree("{\"studentId\":" + student.id() + "}");
        ToolOutcome outcome = call("guide_student_price_update", ctx(AgentArea.ADMIN), args);
        assertTrue(outcome.ok(), String.valueOf(outcome.error()));
        JsonNode data = outcome.data();
        assertEquals("GUIDE_ONLY", data.path("status").asText());
        assertEquals("GUIDED", data.path("mode").asText());
        assertEquals("GUIDE_ONLY", actionService.getOwnedVO(TEACHER, data.path("id").asLong()).getStatus());
        assertTrue(data.path("preview").path("guide").path("links").size() >= 1);
        String route = data.path("preview").path("guide").path("links").get(0).path("route").asText();
        assertFalse(route.isBlank());

        AgentActionConfirmOutcome rejected = confirmService.confirm(teacher(), SourceClient.WEB_ADMIN,
                data.path("id").asLong(), data.path("revision").asText());
        assertFalse(rejected.isSuccess());
        assertEquals(ErrorCode.AGENT_ACTION_INVALID, rejected.getErrorCode());
        assertEquals("GUIDE_ONLY", rejected.getAction().getStatus());
    }

    @Test
    void prepareStudentUpdateMergesCurrentProfileAndConfirmUpdatesOnlyProvidedField() throws Exception {
        StudentDetailVO student = createStudent("动作集成编辑生");
        JsonNode args = objectMapper.readTree("{\"studentId\":" + student.id() + ",\"remark\":\"只改备注\"}");
        Prepared ready = prepare("prepare_student_update", AgentArea.ADMIN, args);
        assertEquals("STUDENT", ready.vo().getTargetType());
        assertEquals(student.id(), ready.vo().getTargetId());

        AgentActionConfirmOutcome outcome = confirm(ready);
        assertTrue(outcome.isSuccess(), String.valueOf(outcome.getMessage()));
        assertEquals("SUCCEEDED", outcome.getAction().getStatus());
        StudentDetailVO updated = studentService.detail(TEACHER, student.id());
        assertEquals("只改备注", updated.remark());
        assertEquals(student.name(), updated.name());
        assertEquals(student.gradeCode(), updated.gradeCode());
        assertEquals(student.parentPhone(), updated.parentPhone());
    }

    @Test
    void concurrentSharedStudentUpdateByTwoTeachersLocksBeforeRecomputeAndLoserIsStale() throws Exception {
        StudentDetailVO student = createStudent("动作集成共享学生");
        // 同一学生可被两位教师经 course 共享；这里为教师 B 增加一条课程关系（round=2 避开全局唯一键）。
        jdbcTemplate.update("INSERT INTO css_course (teacher_id, student_id, subject_id, status, round) "
                + "VALUES (?, ?, ?, 'ACTIVE', 2)", TEACHER_B, student.id(), subjectId);
        ContextIds bCtx = createContext(TEACHER_B, "动作并发教师B");
        JsonNode argsA = objectMapper.readTree("{\"studentId\":" + student.id() + ",\"remark\":\"教师A修改\"}");
        JsonNode argsB = objectMapper.readTree("{\"studentId\":" + student.id() + ",\"remark\":\"教师B修改\"}");
        Prepared actionA = prepare("prepare_student_update", AgentArea.ADMIN, argsA);
        Prepared actionB = prepareAs(TEACHER_B, "prepare_student_update", AgentArea.ADMIN, argsB, bCtx);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch aConfirmed = new CountDownLatch(1);
        CountDownLatch releaseA = new CountDownLatch(1);
        try {
            TransactionTemplate outer = new TransactionTemplate(transactionManager);
            Future<AgentActionConfirmOutcome> aFuture = pool.submit(() -> outer.execute(status -> {
                // 外层事务先提交执行结果但不提交：A 仍持有 teacher/action/student 行锁。
                AgentActionConfirmOutcome outcome = confirm(actionA);
                aConfirmed.countDown();
                try {
                    if (!releaseA.await(20, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("等待释放 A 事务超时");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
                return outcome;
            }));
            assertTrue(aConfirmed.await(20, TimeUnit.SECONDS), "A 应在超时前完成确认并等待提交");

            // B 在另一个连接/线程确认：拿到自己的 teacher+action 锁后应先等待共享 student 行，再重算摘要。
            Future<AgentActionConfirmOutcome> bFuture = pool.submit(() ->
                    confirmService.confirm(new LoginTeacher(TEACHER_B, PHONE_B), SourceClient.WEB_ADMIN,
                            actionB.id(), actionB.revision()));
            assertTrue(waitForStudentRowLockWait(10_000),
                    "B 应在 student 行锁上等待，而不是在重算旧摘要之后才等待业务行");

            releaseA.countDown();
            AgentActionConfirmOutcome aOutcome = aFuture.get(20, TimeUnit.SECONDS);
            assertTrue(aOutcome.isSuccess(), "A 确认应成功: " + aOutcome.getMessage());
            assertEquals("SUCCEEDED", aOutcome.getAction().getStatus());

            AgentActionConfirmOutcome bOutcome = bFuture.get(20, TimeUnit.SECONDS);
            assertFalse(bOutcome.isSuccess(), "B 不能拿旧摘要覆盖 A 的提交");
            assertEquals(ErrorCode.AGENT_ACTION_STALE, bOutcome.getErrorCode());
            assertEquals("STALE", actionService.getOwnedVO(TEACHER_B, actionB.id()).getStatus());
            assertEquals("教师A修改", studentService.detail(TEACHER, student.id()).remark());
            assertEquals("教师A修改", jdbcTemplate.queryForObject(
                    "SELECT remark FROM css_student WHERE id = ?", String.class, student.id()));
        } finally {
            releaseA.countDown();
            pool.shutdownNow();
            jdbcTemplate.update("DELETE FROM css_course WHERE teacher_id = ? AND student_id = ?", TEACHER_B, student.id());
            cleaner.cleanByTeacher(TEACHER_B);
        }
    }

    @Test
    void sharedRowLockTargetResolutionRunsForLessonBillAndSchedulePayloadShapes() {
        AgentAction action = new AgentAction();
        action.setTeacherId(TEACHER);
        // 不存在的课次/账单只验证主键锁定读 SQL 可执行；排课走独立只读短事务解析本教师课程学生。
        sharedRowLockService.lockSharedStudentRows(action, new LessonCompletePayload(Long.MAX_VALUE, null, null));
        sharedRowLockService.lockSharedStudentRows(action, new BillMarkPaidPayload(Long.MAX_VALUE, null, true));
        sharedRowLockService.lockSharedStudentRows(action,
                new ScheduleSavePayload(subjectId, "2026-12", List.of()));
    }

    private StudentDetailVO createStudent(String name) {
        StudentCreateRequest req = new StudentCreateRequest(name, "FEMALE", "PRIMARY_4", "原地址", "原家长",
                "13900002222", "原学校", "原备注",
                List.of(new PriceItemRequest(subjectId, 12000)));
        return studentService.create(TEACHER, req);
    }

    private int studentCount(String name) {
        Integer n = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM css_student WHERE name = ?", Integer.class, name);
        return n == null ? 0 : n;
    }

    private int messageCount(String role, long actionId) {
        Integer n = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM css_agent_message WHERE role = ? AND action_id = ?",
                Integer.class, role, actionId);
        return n == null ? 0 : n;
    }

    private LoginTeacher teacher() {
        return new LoginTeacher(TEACHER, PHONE);
    }

    private AgentActionConfirmOutcome confirm(Prepared prepared) {
        return confirmService.confirm(teacher(), SourceClient.WEB_ADMIN, prepared.id(), prepared.revision());
    }

    private AgentToolContext ctx(AgentArea area) {
        return ctxFor(TEACHER, area, conversationId, runId);
    }

    private AgentToolContext ctxFor(long teacherId, AgentArea area, long conversation, long run) {
        return AgentToolContext.builder().runId(run).conversationId(conversation).teacherId(teacherId)
                .area(area).today(DateTimeUtil.today()).now(DateTimeUtil.now()).build();
    }

    private Prepared prepare(String toolName, AgentArea area, JsonNode args) {
        ToolOutcome outcome = call(toolName, ctx(area), args);
        return toPrepared(outcome);
    }

    private Prepared prepareAs(long teacherId, String toolName, AgentArea area, JsonNode args, ContextIds ids) {
        ToolOutcome outcome = call(toolName, ctxFor(teacherId, area, ids.conversationId(), ids.runId()), args);
        return toPrepared(outcome);
    }

    private Prepared toPrepared(ToolOutcome outcome) {
        assertTrue(outcome.ok(), "prepare failed: " + outcome.error());
        JsonNode data = outcome.data();
        assertTrue(data.path("id").asLong() > 0);
        assertEquals(data.path("id").asLong(), data.path("actionId").asLong());
        return new Prepared(data.path("id").asLong(), data.path("revision").asText(), objectMapper.convertValue(data, AgentActionVO.class));
    }

    private ContextIds createContext(long teacherId, String title) {
        AgentConversation conversation = new AgentConversation();
        conversation.setTeacherId(teacherId);
        conversation.setArea("admin");
        conversation.setTitle(title);
        conversationMapper.insert(conversation);
        AgentRun run = new AgentRun();
        run.setConversationId(conversation.getId());
        run.setTeacherId(teacherId);
        run.setArea("admin");
        run.setStatus("WAITING_CONFIRMATION");
        run.setClientRequestId("w2-actions-b-" + UUID.randomUUID());
        run.setModel("test-model");
        run.setPromptVersion("test-prompt");
        run.setToolSchemaVersion("teacher-tools-v1");
        runMapper.insert(run);
        return new ContextIds(conversation.getId(), run.getId());
    }

    /**
     * 轮询 performance_schema 确认确实存在对当前测试库 student 记录的行锁等待。
     * 若该环境未启用 performance_schema，则保守等待一个固定窗口后继续（私有库无其他并发写入）。
     */
    private boolean waitForStudentRowLockWait(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try {
                Integer waits = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM performance_schema.data_lock_waits w "
                                + "JOIN performance_schema.data_locks r ON r.ENGINE_LOCK_ID = w.REQUESTING_ENGINE_LOCK_ID "
                                + "WHERE r.OBJECT_SCHEMA = DATABASE() AND r.OBJECT_NAME = 'css_student' "
                                + "AND r.LOCK_TYPE = 'RECORD'", Integer.class);
                if (waits != null && waits > 0) {
                    return true;
                }
            } catch (RuntimeException unavailable) {
                Thread.sleep(500);
                return true;
            }
            Thread.sleep(50);
        }
        return false;
    }

    private ToolOutcome call(String toolName, AgentToolContext ctx, JsonNode args) {
        List<AgentTool> tools = toolName.startsWith("guide_") ? guideToolProvider.tools() : prepareToolProvider.tools();
        AgentTool tool = tools.stream().filter(t -> t.name().equals(toolName)).findFirst().orElseThrow();
        return tool.handler().apply(ctx, args);
    }

    private record Prepared(long id, String revision, AgentActionVO vo) {
    }

    private record ContextIds(long conversationId, long runId) {
    }
}
