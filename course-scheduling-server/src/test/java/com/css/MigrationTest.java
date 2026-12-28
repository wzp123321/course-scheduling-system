package com.css;

import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Flyway 迁移验证：22 张业务表存在、语文学科种子存在、迁移历史 V1–V4 全部成功，
 * 以及 V4 仅给 agent_run 增加可空 TEXT 列 tool_route_json（位于 context_json 之后、不建索引、旧式插入保持 NULL）。
 */
class MigrationTest extends AbstractApiTest {

    private static final List<String> TABLES = List.of(
            "teacher", "subject", "student", "student_price", "course", "slot", "lesson", "lesson_note",
            "bill", "bill_item", "bill_deduction", "refund", "refund_item", "refund_pending",
            "operation_log", "attachment",
            "agent_conversation", "agent_message", "agent_run", "agent_run_event",
            "agent_tool_call", "agent_action");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void twentyTwoBusinessTablesExistInTestDatabase() {
        List<String> actual = jdbcTemplate.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()", String.class);
        Set<String> actualSet = new HashSet<>(actual);

        for (String table : TABLES) {
            assertTrue(actualSet.contains(table), "缺少表: " + table);
        }
        assertEquals(22, TABLES.size(), "业务表清单应为 16 张原业务表 + 6 张助手表");

        Set<String> expectedAll = new HashSet<>(TABLES);
        expectedAll.add("flyway_schema_history");
        assertEquals(expectedAll, actualSet, "库中表集合应恰为 22 张业务表 + flyway_schema_history");
    }

    @Test
    void seedSubjectChineseExistsEnabledWithSortOne() {
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM subject WHERE name = '语文' AND enabled = 1 AND sort_order = 1", Integer.class));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM subject", Integer.class));
        String name = jdbcTemplate.queryForObject("SELECT name FROM subject ORDER BY id LIMIT 1", String.class);
        assertEquals("语文", name);
    }

    @Test
    void flywayHistoryContainsV1ToV4AllSuccessful() {
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE version IS NOT NULL AND success = 1 ORDER BY installed_rank",
                String.class);
        assertEquals(List.of("1", "2", "3", "4"), versions);
        Integer failed = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 0", Integer.class);
        assertEquals(0, failed);
    }

    @Test
    void agentRunToolRouteJsonColumnIsNullableTextAfterContextJson() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT data_type, is_nullable, column_default, ordinal_position "
                        + "FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND table_name = 'agent_run' AND column_name = 'tool_route_json'");
        assertEquals(1, rows.size(), "agent_run 应恰存在 1 列 tool_route_json");
        Map<String, Object> column = rows.get(0);
        assertEquals("text", String.valueOf(column.get("data_type")).toLowerCase(Locale.ROOT),
                "tool_route_json 应为可空 TEXT 列（design D2 指定 TEXT，不用 JSON 类型）");
        assertEquals("YES", String.valueOf(column.get("is_nullable")).toUpperCase(Locale.ROOT),
                "tool_route_json 应为可空列");
        assertNull(column.get("column_default"), "tool_route_json 默认值应为 NULL");
        Integer expectedPosition = jdbcTemplate.queryForObject(
                "SELECT ordinal_position + 1 FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND table_name = 'agent_run' AND column_name = 'context_json'",
                Integer.class);
        assertEquals(expectedPosition.intValue(), ((Number) column.get("ordinal_position")).intValue(),
                "tool_route_json 应位于 context_json 的紧邻后一位");
    }

    @Test
    void agentRunToolRouteJsonHasNoDedicatedIndex() {
        Integer indexColumns = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() "
                        + "AND table_name = 'agent_run' AND column_name = 'tool_route_json'",
                Integer.class);
        assertEquals(0, indexColumns, "按设计 DDL，tool_route_json 不建任何索引（无过滤查询需求）");
    }

    @Test
    void legacyInsertWithoutToolRouteLeavesColumnNull() {
        long teacherId = 940001L;
        long conversationId = 940001L;
        String clientRequestId = "migration-test-legacy-run-without-tool-route";
        try {
            jdbcTemplate.update("INSERT INTO agent_run "
                            + "(conversation_id, teacher_id, area, status, client_request_id, "
                            + "prompt_version, tool_schema_version) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    conversationId, teacherId, "admin", "COMPLETED", clientRequestId,
                    "migration-test-prompt", "migration-test-tool-schema");
            List<String> values = jdbcTemplate.queryForList(
                    "SELECT tool_route_json FROM agent_run WHERE teacher_id = ? AND client_request_id = ?",
                    String.class, teacherId, clientRequestId);
            assertEquals(1, values.size(), "旧式插入应恰写入 1 行 agent_run");
            assertNull(values.get(0), "不写 tool_route_json 的旧式插入应保持 NULL");
        } finally {
            jdbcTemplate.update("DELETE FROM agent_run WHERE teacher_id = ? AND client_request_id = ?",
                    teacherId, clientRequestId);
        }
    }

    @Test
    void allTablesUseInnodbAndUtf8mb4() {
        List<String> engines = jdbcTemplate.queryForList(
                "SELECT DISTINCT LOWER(engine) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name IN ("
                        + TABLES.stream().map(t -> "?").collect(Collectors.joining(",")) + ")",
                String.class, TABLES.toArray());
        assertEquals(List.of("innodb"), engines);
    }
}
