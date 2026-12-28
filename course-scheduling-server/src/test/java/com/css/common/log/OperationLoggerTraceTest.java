package com.css.common.log;

import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.log.dto.OperationWriteCommand;
import com.css.common.log.entity.OperationLog;
import com.css.common.security.SourceClientContext;
import com.css.common.trace.TraceContext;
import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * OperationLogger 的 trace_id 落库（tasks 1.3）：
 * 普通请求写 NULL；TraceContext.set/with 写指定 trace；finally 清理、回滚不残留；
 * 显式 OperationWriteCommand.sourceClient 仍优先于 SourceClientContext。
 * <p>本测试使用真实提交的 TransactionTemplate 验证落库，因此每个用例后按测试教师 ID 清理日志。</p>
 */
class OperationLoggerTraceTest extends AbstractApiTest {

    private static final String TRACE = "agent-trace-0001";

    @Autowired
    private OperationLogger operationLogger;

    @Autowired
    private OperationLogMapper operationLogMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUpTransactionTemplate() {
        transactionTemplate = new TransactionTemplate(transactionManager);
        TraceContext.clear();
        SourceClientContext.clear();
    }

    @AfterEach
    void clearContextsAndTestLogs() {
        TraceContext.clear();
        SourceClientContext.clear();
        jdbcTemplate.update("DELETE FROM css_operation_log WHERE teacher_id BETWEEN ? AND ?", 940000L, 940099L);
    }

    @Test
    void ordinaryRequestWritesNullTraceId() {
        SourceClientContext.set(SourceClient.MINIAPP);
        Long id = transactionTemplate.execute(status ->
                operationLogger.write(command(940001L, SourceClient.WEB_ADMIN)));
        assertNotNull(id);

        OperationLog log = operationLogMapper.selectById(id);
        assertNotNull(log);
        assertNull(log.getTraceId(), "未设置 TraceContext 的普通请求必须写 NULL");
        assertEquals("web-admin", log.getSourceClient());
        assertEquals("web-admin", jdbcTemplate.queryForObject(
                "SELECT source_client FROM css_operation_log WHERE id = ?", String.class, id));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT trace_id FROM css_operation_log WHERE id = ?", String.class, id));
        assertNull(TraceContext.get());
    }

    @Test
    void traceContextWithIsPersistedToColumnAndClearedAfterCommit() {
        AtomicReference<Long> idRef = new AtomicReference<>();
        String returned = TraceContext.with(TRACE, () -> {
            assertEquals(TRACE, TraceContext.get());
            idRef.set(transactionTemplate.execute(status ->
                    operationLogger.write(command(940002L, SourceClient.WEB_ADMIN))));
            return "completed";
        });

        assertEquals("completed", returned);
        assertNull(TraceContext.get(), "with 结束后必须清理/恢复上下文");
        Long id = idRef.get();
        assertNotNull(id);
        OperationLog log = operationLogMapper.selectById(id);
        assertEquals(TRACE, log.getTraceId());
        assertEquals(TRACE, jdbcTemplate.queryForObject(
                "SELECT trace_id FROM css_operation_log WHERE id = ?", String.class, id));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_operation_log WHERE trace_id = ?", Integer.class, TRACE));
    }

    @Test
    void explicitSourceClientWinsOverContextWhileTraceStillComesFromTraceContext() {
        SourceClientContext.set(SourceClient.MINIAPP);
        TraceContext.set("agent-trace-set-0002");
        Long id = transactionTemplate.execute(status ->
                operationLogger.write(command(940003L, SourceClient.WEB_WORKBENCH)));
        assertNotNull(id);

        OperationLog log = operationLogMapper.selectById(id);
        assertEquals("web-workbench", log.getSourceClient(),
                "OperationWriteCommand.sourceClient 应优先于 SourceClientContext");
        assertEquals("agent-trace-set-0002", log.getTraceId());
        assertEquals("web-workbench", jdbcTemplate.queryForObject(
                "SELECT source_client FROM css_operation_log WHERE id = ?", String.class, id));
        TraceContext.clear();
        assertNull(TraceContext.get());
    }

    @Test
    void rollbackAndExceptionPathRestoreTraceContextAndLeaveNoLogRow() {
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> TraceContext.with("agent-trace-rollback-0003", () -> {
                    assertEquals("agent-trace-rollback-0003", TraceContext.get());
                    return transactionTemplate.execute(status -> {
                        Long id = operationLogger.write(command(940004L, SourceClient.WEB_ADMIN));
                        assertNotNull(id);
                        throw new IllegalStateException("force rollback");
                    });
                }));
        assertNotNull(thrown);
        assertNull(TraceContext.get(), "业务异常/回滚后 finally 必须恢复上下文，不得泄漏到复用线程");
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_operation_log WHERE teacher_id = ?", Integer.class, 940004L),
                "回滚后不应残留操作日志");
    }

    private static OperationWriteCommand command(long teacherId, SourceClient sourceClient) {
        return new OperationWriteCommand(
                teacherId, 940099L,
                OperationObjectType.LESSON, 9001L, OperationAction.LESSON_COMPLETE,
                "PENDING", "COMPLETED",
                "完成课次", null,
                List.of(), sourceClient);
    }
}
