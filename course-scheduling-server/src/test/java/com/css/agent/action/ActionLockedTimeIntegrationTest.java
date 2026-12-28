package com.css.agent.action;

import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentRun;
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
import com.css.common.web.ErrorCode;
import com.css.student.dto.PriceItemRequest;
import com.css.student.dto.StudentCreateRequest;
import com.css.student.service.StudentService;
import com.css.student.vo.StudentDetailVO;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 锁内时间验证：用可注入 MutableClock 模拟确认线程已经完成外层预检、但还在等待动作锁时
 * 跨过期时刻/跨午夜，确认最终过期判断与确认时间取锁后的服务端时间。
 */
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/course_scheduling_test_w2_actions_time?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true",
        "app.agent.enabled=true",
        "app.agent.base-url=https://api.example.com/v1",
        "app.agent.api-key=sk-w2-actions-test-fake",
        "app.agent.model=fake-model",
        "app.agent.allowed-base-urls=https://api.example.com/v1",
        "app.agent.retry-backoff-ms=0",
        "app.agent.heartbeat-ms=60000"
})
@Import(ActionLockedTimeIntegrationTest.MutableClockConfig.class)
class ActionLockedTimeIntegrationTest extends AbstractApiTest {

    private static final long TEACHER = 980011L;
    private static final String PHONE = "13800098011";
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    // 外层预检中的懒过期（AgentActionService.getOwned）读的是系统时钟而非可注入 Clock，
    // 因此 T0 必须晚于真实当前时间：取至少 2 分钟后的下一个 23:59:30，确保确认线程到达动作锁前不会被真实时间提前过期。
    private static final LocalDateTime T0 = nextFutureLateEvening();

    private static LocalDateTime nextFutureLateEvening() {
        LocalDateTime now = LocalDateTime.now(ZONE);
        LocalDateTime candidate = now.toLocalDate().atTime(23, 59, 30);
        return candidate.isBefore(now.plusMinutes(2)) ? candidate.plusDays(1) : candidate;
    }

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
    @Autowired
    private AgentRunRegistry runRegistry;
    @Autowired
    private MutableClock clock;

    private Long subjectId;
    private Long conversationId;
    private Long runId;

    @BeforeEach
    void setUp() {
        clock.set(T0);
        jdbcTemplate.update("INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city) VALUES (?, ?, 'x', '动作时间测试教师', '')",
                TEACHER, PHONE);
        cleaner.cleanByTeacher(TEACHER);
        subjectId = jdbcTemplate.queryForObject("SELECT id FROM css_subject WHERE enabled = 1 ORDER BY id LIMIT 1", Long.class);
        AgentConversation conversation = new AgentConversation();
        conversation.setTeacherId(TEACHER);
        conversation.setArea("admin");
        conversation.setTitle("动作锁内时间测试");
        conversationMapper.insert(conversation);
        conversationId = conversation.getId();
        AgentRun run = new AgentRun();
        run.setConversationId(conversationId);
        run.setTeacherId(TEACHER);
        run.setArea("admin");
        run.setStatus("WAITING_CONFIRMATION");
        run.setClientRequestId("w2-actions-time-" + UUID.randomUUID());
        run.setModel("test-model");
        run.setPromptVersion("test-prompt");
        run.setToolSchemaVersion("teacher-tools-v1");
        runMapper.insert(run);
        runId = run.getId();
    }

    @AfterEach
    void tearDown() {
        cleaner.cleanByTeacher(TEACHER);
    }

    @Test
    void expiryUsesServerTimeReadAfterWaitingOnActionLockAcrossExpiryAndMidnight() throws Exception {
        StudentDetailVO student = createStudent("动作时间过期生");
        Prepared action = prepareUpdate(student.id(), "不应写入的备注");
        jdbcTemplate.update("UPDATE css_agent_action SET expires_at = ? WHERE id = ?",
                Timestamp.valueOf(T0.plusSeconds(60)), action.id());

        AtomicReference<AgentActionConfirmOutcome> result = new AtomicReference<>();
        ReentrantLock actionLock = runRegistry.actionLock(action.id());
        actionLock.lock();
        Thread waiter = new Thread(() -> result.set(confirm(action)), "confirm-expiry-wait");
        try {
            waiter.start();
            waitBlockedInConfirm(waiter);
            // 外层预检已在 T0 通过；等锁期间跨过 00:00 且跨过 expires_at(00:00:30)。
            clock.advance(Duration.ofSeconds(120));
        } finally {
            actionLock.unlock();
            waiter.join(20_000);
        }
        assertFalse(waiter.isAlive(), "确认线程应在释放动作锁后结束");
        AgentActionConfirmOutcome outcome = result.get();
        assertFalse(outcome.isSuccess());
        assertEquals(ErrorCode.AGENT_ACTION_EXPIRED, outcome.getErrorCode());
        assertEquals("EXPIRED", actionService.getOwnedVO(TEACHER, action.id()).getStatus());
        assertEquals("原备注", studentService.detail(TEACHER, student.id()).remark());
    }

    @Test
    void confirmedExecutedAndResultTimesUseClockReadAfterLockWait() throws Exception {
        StudentDetailVO student = createStudent("动作时间确认生");
        Prepared action = prepareUpdate(student.id(), "锁后时间确认写入");
        jdbcTemplate.update("UPDATE css_agent_action SET expires_at = ? WHERE id = ?",
                Timestamp.valueOf(T0.plusDays(1)), action.id());

        AtomicReference<AgentActionConfirmOutcome> result = new AtomicReference<>();
        ReentrantLock actionLock = runRegistry.actionLock(action.id());
        actionLock.lock();
        Thread waiter = new Thread(() -> result.set(confirm(action)), "confirm-time-wait");
        try {
            waiter.start();
            waitBlockedInConfirm(waiter);
            clock.advance(Duration.ofHours(2));
        } finally {
            actionLock.unlock();
            waiter.join(20_000);
        }
        assertFalse(waiter.isAlive(), "确认线程应在释放动作锁后结束");
        AgentActionConfirmOutcome outcome = result.get();
        assertTrue(outcome.isSuccess(), String.valueOf(outcome.getMessage()));
        AgentActionVO vo = actionService.getOwnedVO(TEACHER, action.id());
        assertEquals("SUCCEEDED", vo.getStatus());
        assertEquals(T0.plusHours(2), vo.getConfirmedAt());
        assertEquals(T0.plusHours(2), vo.getExecutedAt());
        assertEquals("锁后时间确认写入", studentService.detail(TEACHER, student.id()).remark());
    }

    private void waitBlockedInConfirm(Thread thread) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            if (thread.getState() == Thread.State.WAITING) {
                for (StackTraceElement frame : thread.getStackTrace()) {
                    if (frame.getClassName().equals(AgentActionConfirmService.class.getName())
                            && frame.getMethodName().equals("confirm")) {
                        return;
                    }
                }
            }
            Thread.sleep(20);
        }
        throw new AssertionError("确认线程未进入等待动作锁的状态 state=" + thread.getState()
                + " alive=" + thread.isAlive());
    }

    private StudentDetailVO createStudent(String name) {
        return studentService.create(TEACHER, new StudentCreateRequest(name, "FEMALE", "PRIMARY_4", "地址", "家长",
                "13900003333", "测试学校", "原备注",
                List.of(new PriceItemRequest(subjectId, 12000))));
    }

    private Prepared prepareUpdate(Long studentId, String remark) throws Exception {
        JsonNode args = objectMapper.readTree("{\"studentId\":" + studentId + ",\"remark\":\"" + remark + "\"}");
        AgentToolContext ctx = AgentToolContext.builder().runId(runId).conversationId(conversationId)
                .teacherId(TEACHER).area(AgentArea.ADMIN).today(clock.instant().atZone(ZONE).toLocalDate())
                .now(LocalDateTime.now(clock)).build();
        AgentTool tool = prepareToolProvider.tools().stream()
                .filter(t -> t.name().equals("prepare_student_update")).findFirst().orElseThrow();
        ToolOutcome outcome = tool.handler().apply(ctx, args);
        assertTrue(outcome.ok(), "prepare failed: " + outcome.error());
        JsonNode data = outcome.data();
        return new Prepared(data.path("id").asLong(), data.path("revision").asText());
    }

    private AgentActionConfirmOutcome confirm(Prepared prepared) {
        return confirmService.confirm(new LoginTeacher(TEACHER, PHONE), SourceClient.WEB_ADMIN,
                prepared.id(), prepared.revision());
    }

    private record Prepared(long id, String revision) {
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class MutableClockConfig {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(T0.atZone(ZONE).toInstant(), ZONE);
        }
    }

    static final class MutableClock extends Clock {
        private final ZoneId zone;
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial, ZoneId zone) {
            this.zone = zone;
            this.current = new AtomicReference<>(initial);
        }

        void set(LocalDateTime localDateTime) {
            current.set(localDateTime.atZone(zone).toInstant());
        }

        void advance(Duration duration) {
            current.updateAndGet(instant -> instant.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(current.get(), zone);
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
