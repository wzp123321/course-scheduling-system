package com.css.agent;

import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * V3 增量迁移结构断言（tasks 1.1）：
 * 6 张助手表、关键必填/可空列、生成列、3 个唯一键、19 个普通索引（含 operation_log.trace_id）。
 */
class AgentSchemaMigrationTest extends AbstractApiTest {

    private static final String AGENT_TABLES_SQL =
            "('agent_conversation','agent_message','agent_run','agent_run_event','agent_tool_call','agent_action')";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void sixAgentTablesExistWithApprovedColumns() {
        Map<String, Set<String>> expected = Map.ofEntries(
                Map.entry("agent_conversation", Set.of(
                        "id", "teacher_id", "area", "title", "summary", "summary_until_message_id",
                        "summary_updated_at", "purged_at", "created_at", "updated_at")),
                Map.entry("agent_message", Set.of(
                        "id", "conversation_id", "run_id", "teacher_id", "role", "content",
                        "meta_json", "action_id", "created_at")),
                Map.entry("agent_run", Set.of(
                        "id", "conversation_id", "teacher_id", "area", "status", "client_request_id",
                        "context_json", "model", "prompt_version", "tool_schema_version",
                        "prompt_tokens", "completion_tokens", "total_tokens", "reserved_tokens",
                        "model_calls", "step_count", "cancel_requested", "error_code", "error_message",
                        "final_message_id", "started_at", "finished_at", "created_at", "updated_at",
                        "running_conversation_id")),
                Map.entry("agent_run_event", Set.of(
                        "id", "run_id", "seq", "event_type", "payload_json", "created_at")),
                Map.entry("agent_tool_call", Set.of(
                        "id", "run_id", "provider_call_id", "tool_name", "tool_type", "tool_group",
                        "status", "arguments_digest", "object_ids_json", "data_categories",
                        "duration_ms", "error_code", "created_at", "finished_at")),
                Map.entry("agent_action", Set.of(
                        "id", "run_id", "conversation_id", "teacher_id", "area", "mode", "kind",
                        "target_type", "target_id", "payload_json", "preview_json", "revision",
                        "impact_digest", "status", "expires_at", "confirmed_at", "executed_at",
                        "result_json", "error_code", "error_message", "trace_id", "created_at")));

        for (Map.Entry<String, Set<String>> entry : expected.entrySet()) {
            Set<String> actual = columns(entry.getKey());
            Set<String> missing = new HashSet<>(entry.getValue());
            missing.removeAll(actual);
            assertTrue(missing.isEmpty(), entry.getKey() + " 缺少列: " + missing);
        }
        Set<String> operationLogColumns = columns("operation_log");
        assertTrue(operationLogColumns.contains("trace_id"), "operation_log 应新增 trace_id 列");
    }

    @Test
    void criticalColumnsPreserveRequiredNullabilityDefaultsAndGeneratedColumn() {
        assertColumn("agent_conversation", "area", "NO", "varchar(16)", null);
        assertColumn("agent_conversation", "summary", "YES", "longtext", null);
        assertColumn("agent_conversation", "summary_until_message_id", "YES", "bigint", null);
        assertColumn("agent_conversation", "summary_updated_at", "YES", "datetime", null);
        assertColumn("agent_conversation", "purged_at", "YES", "datetime", null);

        assertColumn("agent_message", "run_id", "YES", "bigint", null);
        assertColumn("agent_message", "meta_json", "YES", "longtext", null);
        assertColumn("agent_message", "action_id", "YES", "bigint", null);
        assertColumn("agent_message", "content", "NO", "longtext", null);

        assertColumn("agent_run", "status", "NO", "varchar(24)", null);
        assertColumn("agent_run", "client_request_id", "NO", "varchar(64)", null);
        assertColumn("agent_run", "prompt_version", "NO", "varchar(32)", null);
        assertColumn("agent_run", "tool_schema_version", "NO", "varchar(32)", null);
        assertColumn("agent_run", "total_tokens", "NO", "int", "0");
        assertColumn("agent_run", "reserved_tokens", "NO", "int", "0");
        assertColumn("agent_run", "model", "NO", "varchar(128)", "");
        assertColumn("agent_run", "cancel_requested", "NO", "tinyint(1)", "0");
        assertColumn("agent_run", "context_json", "YES", "longtext", null);
        assertColumn("agent_run", "error_message", "YES", "varchar(500)", null);

        Map<String, Object> generated = column("agent_run", "running_conversation_id");
        assertTrue(String.valueOf(generated.get("extra")).toUpperCase(Locale.ROOT).contains("GENERATED"),
                "running_conversation_id 应为生成列");
        String expression = String.valueOf(generated.get("gen_expr")).toLowerCase(Locale.ROOT);
        assertTrue(expression.contains("status") && expression.contains("conversation_id"),
                "生成列表达式应基于 status 与 conversation_id");

        assertColumn("agent_action", "target_type", "NO", "varchar(32)", null);
        assertColumn("agent_action", "target_id", "YES", "bigint", null);
        assertColumn("agent_action", "revision", "NO", "char(64)", null);
        assertColumn("agent_action", "impact_digest", "NO", "char(64)", null);
        assertColumn("agent_action", "status", "NO", "varchar(16)", null);
        assertColumn("agent_action", "trace_id", "NO", "varchar(64)", null);
        assertColumn("agent_action", "expires_at", "YES", "datetime", null);

        assertColumn("operation_log", "trace_id", "YES", "varchar(64)", null);
    }

    @Test
    void uniqueKeysAndQueryIndexesMatchApprovedDdl() {
        Map<String, List<String>> runIndexes = indexColumns("agent_run");
        assertEquals(List.of("teacher_id", "client_request_id"), runIndexes.get("uk_agent_run_client_request"));
        assertEquals(List.of("running_conversation_id"), runIndexes.get("uk_agent_run_running_conversation"));
        assertEquals(List.of("conversation_id", "created_at"), runIndexes.get("idx_agent_run_conv_created"));
        assertEquals(List.of("teacher_id", "status"), runIndexes.get("idx_agent_run_teacher_status"));
        assertEquals(List.of("teacher_id", "created_at"), runIndexes.get("idx_agent_run_teacher_created"));
        assertEquals(List.of("status", "created_at"), runIndexes.get("idx_agent_run_status_created"));
        assertEquals(List.of("created_at"), runIndexes.get("idx_agent_run_created"));

        Map<String, List<String>> eventIndexes = indexColumns("agent_run_event");
        assertEquals(List.of("run_id", "seq"), eventIndexes.get("uk_agent_event_run_seq"));
        assertEquals(List.of("created_at"), eventIndexes.get("idx_agent_event_created"));

        Map<String, List<String>> conversationIndexes = indexColumns("agent_conversation");
        assertEquals(List.of("teacher_id", "area", "updated_at"),
                conversationIndexes.get("idx_agent_conv_teacher_area_updated"));
        assertEquals(List.of("updated_at"), conversationIndexes.get("idx_agent_conv_updated"));

        Map<String, List<String>> actionIndexes = indexColumns("agent_action");
        assertEquals(List.of("run_id"), actionIndexes.get("idx_agent_action_run"));
        assertEquals(List.of("conversation_id", "id"), actionIndexes.get("idx_agent_action_conv"));
        assertEquals(List.of("teacher_id", "status"), actionIndexes.get("idx_agent_action_teacher_status"));
        assertEquals(List.of("status", "expires_at"), actionIndexes.get("idx_agent_action_status_expires"));
        assertEquals(List.of("trace_id"), actionIndexes.get("idx_agent_action_trace"));

        Map<String, List<String>> operationLogIndexes = indexColumns("operation_log");
        assertEquals(List.of("trace_id"), operationLogIndexes.get("idx_oplog_trace"));

        assertTrue(isUnique("agent_run", "uk_agent_run_client_request"));
        assertTrue(isUnique("agent_run", "uk_agent_run_running_conversation"));
        assertTrue(isUnique("agent_run_event", "uk_agent_event_run_seq"));

        Integer uniqueCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT table_name, index_name) FROM information_schema.statistics "
                        + "WHERE table_schema = DATABASE() AND table_name IN " + AGENT_TABLES_SQL
                        + " AND non_unique = 0 AND index_name <> 'PRIMARY'", Integer.class);
        assertEquals(3, uniqueCount, "助手表应恰有 3 个唯一键（不含主键）");

        Integer normalCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT table_name, index_name) FROM information_schema.statistics "
                        + "WHERE table_schema = DATABASE() AND non_unique = 1 AND (table_name IN "
                        + AGENT_TABLES_SQL + " OR index_name = 'idx_oplog_trace')", Integer.class);
        assertEquals(19, normalCount, "助手表 18 个普通索引 + operation_log.trace_id 索引应恰为 19 个（不含主键）");
    }

    @Test
    @Transactional
    void legacyStyleOperationLogInsertLeavesTraceIdNull() {
        jdbcTemplate.update("INSERT INTO operation_log "
                        + "(teacher_id, student_id, object_type, object_id, action, remark, actor_id, source_client) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                930001L, 930002L, "LESSON", 930003L, "LESSON_COMPLETE", "", 930001L, "web-admin");
        Long id = jdbcTemplate.queryForObject(
                "SELECT id FROM operation_log WHERE teacher_id = ? ORDER BY id DESC LIMIT 1", Long.class, 930001L);
        assertNotNull(id);
        assertNull(jdbcTemplate.queryForObject("SELECT trace_id FROM operation_log WHERE id = ?", String.class, id),
                "不指定 trace_id 的旧式插入应保持 NULL");
    }

    private Set<String> columns(String table) {
        return new HashSet<>(jdbcTemplate.queryForList(
                "SELECT LOWER(column_name) FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() AND table_name = ?", String.class, table));
    }

    private Map<String, Object> column(String table, String column) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT is_nullable AS nullable, column_type AS col_type, column_default AS col_default, "
                        + "extra AS extra, generation_expression AS gen_expr "
                        + "FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND table_name = ? AND column_name = ?", table, column);
        assertEquals(1, rows.size(), "应存在列 " + table + "." + column);
        return rows.get(0);
    }

    private void assertColumn(String table, String column, String nullable, String type, String defaultValue) {
        Map<String, Object> actual = column(table, column);
        assertEquals(nullable, actual.get("nullable"), table + "." + column + " 可空性不符");
        assertEquals(type.toLowerCase(Locale.ROOT),
                normalizeType(type, String.valueOf(actual.get("col_type"))),
                table + "." + column + " 类型不符");
        if (defaultValue == null) {
            assertNull(actual.get("col_default"), table + "." + column + " 默认值应为 NULL");
        } else {
            assertEquals(defaultValue, String.valueOf(actual.get("col_default")),
                    table + "." + column + " 默认值不符");
        }
    }

    /**
     * MySQL 5.7 的 information_schema.columns.column_type 对整数类型带显示宽度（bigint(20)、int(11)），
     * MySQL 8.0 不带；期望值未显式写宽度时去掉实际的整数显示宽度再比较，tinyint(1) 等保留精确匹配。
     */
    private static String normalizeType(String expectedType, String actualType) {
        String actualLower = actualType.toLowerCase(Locale.ROOT);
        if (expectedType.contains("(")) {
            return actualLower;
        }
        return actualLower.replaceFirst("^(tinyint|smallint|mediumint|int|bigint)\\(\\d+\\)$", "$1");
    }

    private Map<String, List<String>> indexColumns(String table) {
        Map<String, List<String>> indexes = new LinkedHashMap<>();
        jdbcTemplate.query("SELECT index_name, column_name FROM information_schema.statistics "
                        + "WHERE table_schema = DATABASE() AND table_name = ? AND index_name <> 'PRIMARY' "
                        + "ORDER BY index_name, seq_in_index",
                rs -> {
                    indexes.computeIfAbsent(rs.getString("index_name"), ignored -> new ArrayList<>())
                            .add(rs.getString("column_name"));
                }, table);
        return indexes;
    }

    private boolean isUnique(String table, String index) {
        Integer nonUnique = jdbcTemplate.queryForObject(
                "SELECT non_unique FROM information_schema.statistics WHERE table_schema = DATABASE() "
                        + "AND table_name = ? AND index_name = ? LIMIT 1", Integer.class, table, index);
        return nonUnique != null && nonUnique == 0;
    }
}
