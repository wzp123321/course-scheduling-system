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
 * 助手表结构断言（db/v1.0/09_agent.sql）：
 * 6 张 css_ 前缀助手表、关键必填/可空列、生成列、3 个唯一键、18 个普通索引（另含 css_operation_log.trace_id 索引）。
 */
class AgentSchemaMigrationTest extends AbstractApiTest {

    private static final String AGENT_TABLES_SQL =
            "('css_agent_conversation','css_agent_message','css_agent_run','css_agent_run_event',"
                    + "'css_agent_tool_call','css_agent_action')";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void sixAgentTablesExistWithApprovedColumns() {
        Map<String, Set<String>> expected = Map.ofEntries(
                Map.entry("css_agent_conversation", Set.of(
                        "id", "teacher_id", "area", "title", "summary", "summary_until_message_id",
                        "summary_updated_at", "purged_at", "create_time", "update_time")),
                Map.entry("css_agent_message", Set.of(
                        "id", "conversation_id", "run_id", "teacher_id", "role", "content",
                        "meta_json", "action_id", "create_time", "update_time")),
                Map.entry("css_agent_run", Set.of(
                        "id", "conversation_id", "teacher_id", "area", "status", "client_request_id",
                        "context_json", "tool_route_json", "model", "prompt_version", "tool_schema_version",
                        "prompt_tokens", "completion_tokens", "total_tokens", "reserved_tokens",
                        "model_calls", "step_count", "cancel_requested", "error_code", "error_message",
                        "final_message_id", "started_at", "finished_at", "create_time", "update_time",
                        "running_conversation_id")),
                Map.entry("css_agent_run_event", Set.of(
                        "id", "run_id", "seq", "event_type", "payload_json", "create_time", "update_time")),
                Map.entry("css_agent_tool_call", Set.of(
                        "id", "run_id", "provider_call_id", "tool_name", "tool_type", "tool_group",
                        "status", "arguments_digest", "object_ids_json", "data_categories",
                        "duration_ms", "error_code", "create_time", "finished_at", "update_time")),
                Map.entry("css_agent_action", Set.of(
                        "id", "run_id", "conversation_id", "teacher_id", "area", "mode", "kind",
                        "target_type", "target_id", "payload_json", "preview_json", "revision",
                        "impact_digest", "status", "expires_at", "confirmed_at", "executed_at",
                        "result_json", "error_code", "error_message", "trace_id", "create_time", "update_time")));

        for (Map.Entry<String, Set<String>> entry : expected.entrySet()) {
            Set<String> actual = columns(entry.getKey());
            Set<String> missing = new HashSet<>(entry.getValue());
            missing.removeAll(actual);
            assertTrue(missing.isEmpty(), entry.getKey() + " 缺少列: " + missing);
        }
        Set<String> operationLogColumns = columns("css_operation_log");
        assertTrue(operationLogColumns.contains("trace_id"), "css_operation_log 应含 trace_id 列");
        assertTrue(operationLogColumns.contains("create_time"), "css_operation_log 应含 create_time 列");
        assertTrue(operationLogColumns.contains("update_time"), "css_operation_log 应含 update_time 列");
    }

    @Test
    void criticalColumnsPreserveRequiredNullabilityDefaultsAndGeneratedColumn() {
        assertColumn("css_agent_conversation", "area", "NO", "varchar(16)", null);
        assertColumn("css_agent_conversation", "summary", "YES", "longtext", null);
        assertColumn("css_agent_conversation", "summary_until_message_id", "YES", "bigint", null);
        assertColumn("css_agent_conversation", "summary_updated_at", "YES", "datetime", null);
        assertColumn("css_agent_conversation", "purged_at", "YES", "datetime", null);
        assertColumn("css_agent_conversation", "create_time", "NO", "datetime", "CURRENT_TIMESTAMP");
        assertColumn("css_agent_conversation", "update_time", "NO", "datetime", "CURRENT_TIMESTAMP");

        assertColumn("css_agent_message", "run_id", "YES", "bigint", null);
        assertColumn("css_agent_message", "meta_json", "YES", "longtext", null);
        assertColumn("css_agent_message", "action_id", "YES", "bigint", null);
        assertColumn("css_agent_message", "content", "NO", "longtext", null);

        assertColumn("css_agent_run", "status", "NO", "varchar(24)", null);
        assertColumn("css_agent_run", "client_request_id", "NO", "varchar(64)", null);
        assertColumn("css_agent_run", "prompt_version", "NO", "varchar(32)", null);
        assertColumn("css_agent_run", "tool_schema_version", "NO", "varchar(32)", null);
        assertColumn("css_agent_run", "total_tokens", "NO", "int", "0");
        assertColumn("css_agent_run", "reserved_tokens", "NO", "int", "0");
        assertColumn("css_agent_run", "model", "NO", "varchar(128)", "");
        assertColumn("css_agent_run", "cancel_requested", "NO", "tinyint(1)", "0");
        assertColumn("css_agent_run", "context_json", "YES", "longtext", null);
        assertColumn("css_agent_run", "tool_route_json", "YES", "text", null);
        assertColumn("css_agent_run", "error_message", "YES", "varchar(500)", null);

        Map<String, Object> generated = column("css_agent_run", "running_conversation_id");
        assertTrue(String.valueOf(generated.get("extra")).toUpperCase(Locale.ROOT).contains("GENERATED"),
                "running_conversation_id 应为生成列");
        String expression = String.valueOf(generated.get("gen_expr")).toLowerCase(Locale.ROOT);
        assertTrue(expression.contains("status") && expression.contains("conversation_id"),
                "生成列表达式应基于 status 与 conversation_id");

        assertColumn("css_agent_action", "target_type", "NO", "varchar(32)", null);
        assertColumn("css_agent_action", "target_id", "YES", "bigint", null);
        assertColumn("css_agent_action", "revision", "NO", "char(64)", null);
        assertColumn("css_agent_action", "impact_digest", "NO", "char(64)", null);
        assertColumn("css_agent_action", "status", "NO", "varchar(16)", null);
        assertColumn("css_agent_action", "trace_id", "NO", "varchar(64)", null);
        assertColumn("css_agent_action", "expires_at", "YES", "datetime", null);

        assertColumn("css_operation_log", "trace_id", "YES", "varchar(64)", null);
    }

    @Test
    void uniqueKeysAndQueryIndexesMatchApprovedDdl() {
        Map<String, List<String>> runIndexes = indexColumns("css_agent_run");
        assertEquals(List.of("teacher_id", "client_request_id"), runIndexes.get("uk_css_agent_run_client_request"));
        assertEquals(List.of("running_conversation_id"), runIndexes.get("uk_css_agent_run_running_conversation"));
        assertEquals(List.of("conversation_id", "create_time"), runIndexes.get("idx_css_agent_run_conv_created"));
        assertEquals(List.of("teacher_id", "status"), runIndexes.get("idx_css_agent_run_teacher_status"));
        assertEquals(List.of("teacher_id", "create_time"), runIndexes.get("idx_css_agent_run_teacher_created"));
        assertEquals(List.of("status", "create_time"), runIndexes.get("idx_css_agent_run_status_created"));
        assertEquals(List.of("create_time"), runIndexes.get("idx_css_agent_run_created"));

        Map<String, List<String>> eventIndexes = indexColumns("css_agent_run_event");
        assertEquals(List.of("run_id", "seq"), eventIndexes.get("uk_css_agent_run_event_run_seq"));
        assertEquals(List.of("create_time"), eventIndexes.get("idx_css_agent_run_event_created"));

        Map<String, List<String>> conversationIndexes = indexColumns("css_agent_conversation");
        assertEquals(List.of("teacher_id", "area", "update_time"),
                conversationIndexes.get("idx_css_agent_conversation_teacher_area_updated"));
        assertEquals(List.of("update_time"), conversationIndexes.get("idx_css_agent_conversation_updated"));

        Map<String, List<String>> actionIndexes = indexColumns("css_agent_action");
        assertEquals(List.of("run_id"), actionIndexes.get("idx_css_agent_action_run"));
        assertEquals(List.of("conversation_id", "id"), actionIndexes.get("idx_css_agent_action_conv"));
        assertEquals(List.of("teacher_id", "status"), actionIndexes.get("idx_css_agent_action_teacher_status"));
        assertEquals(List.of("status", "expires_at"), actionIndexes.get("idx_css_agent_action_status_expires"));
        assertEquals(List.of("trace_id"), actionIndexes.get("idx_css_agent_action_trace"));

        Map<String, List<String>> operationLogIndexes = indexColumns("css_operation_log");
        assertEquals(List.of("trace_id"), operationLogIndexes.get("idx_css_operation_log_trace"));

        assertTrue(isUnique("css_agent_run", "uk_css_agent_run_client_request"));
        assertTrue(isUnique("css_agent_run", "uk_css_agent_run_running_conversation"));
        assertTrue(isUnique("css_agent_run_event", "uk_css_agent_run_event_run_seq"));

        Integer uniqueCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT table_name, index_name) FROM information_schema.statistics "
                        + "WHERE table_schema = DATABASE() AND table_name IN " + AGENT_TABLES_SQL
                        + " AND non_unique = 0 AND index_name <> 'PRIMARY'", Integer.class);
        assertEquals(3, uniqueCount, "助手表应恰有 3 个唯一键（不含主键）");

        Integer normalCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT table_name, index_name) FROM information_schema.statistics "
                        + "WHERE table_schema = DATABASE() AND non_unique = 1 AND (table_name IN "
                        + AGENT_TABLES_SQL + " OR index_name = 'idx_css_operation_log_trace')", Integer.class);
        assertEquals(19, normalCount, "助手表 18 个普通索引 + css_operation_log.trace_id 索引应恰为 19 个（不含主键）");
    }

    @Test
    @Transactional
    void legacyStyleOperationLogInsertLeavesTraceIdNull() {
        jdbcTemplate.update("INSERT INTO css_operation_log "
                        + "(teacher_id, student_id, object_type, object_id, action, remark, actor_id, source_client) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                930001L, 930002L, "LESSON", 930003L, "LESSON_COMPLETE", "", 930001L, "web-admin");
        Long id = jdbcTemplate.queryForObject(
                "SELECT id FROM css_operation_log WHERE teacher_id = ? ORDER BY id DESC LIMIT 1", Long.class, 930001L);
        assertNotNull(id);
        assertNull(jdbcTemplate.queryForObject("SELECT trace_id FROM css_operation_log WHERE id = ?", String.class, id),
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
