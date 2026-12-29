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
 * 建表脚本验证（db/v1.0）：25 张 css_ 前缀业务表存在、公共字段齐全、语文学科、字典、行政区划与默认时段种子存在，
 * 以及 agent_run.tool_route_json 为可空 TEXT 列（位于 context_json 之后、不建索引、未写入时保持 NULL）。
 */
class MigrationTest extends AbstractApiTest {

    private static final List<String> TABLES = List.of(
            "css_teacher", "css_subject", "css_student", "css_student_price", "css_course",
            "css_slot", "css_lesson", "css_lesson_note",
            "css_bill", "css_bill_item", "css_bill_deduction", "css_refund", "css_refund_item", "css_refund_pending",
            "css_operation_log", "css_attachment", "css_dict_item", "css_region", "css_default_slot",
            "css_agent_conversation", "css_agent_message", "css_agent_run", "css_agent_run_event",
            "css_agent_tool_call", "css_agent_action");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void twentyThreeBusinessTablesExistInTestDatabase() {
        List<String> actual = jdbcTemplate.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = DATABASE()", String.class);
        Set<String> actualSet = new HashSet<>(actual);

        for (String table : TABLES) {
            assertTrue(actualSet.contains(table), "缺少表: " + table);
        }
        assertEquals(25, TABLES.size(), "业务表清单应为 19 张业务表 + 6 张助手表");

        assertEquals(new HashSet<>(TABLES), actualSet, "库中表集合应恰为 25 张 css_ 前缀业务表");
    }

    @Test
    void allTablesFollowNamingAndCommonColumnStandard() {
        for (String table : TABLES) {
            assertTrue(table.startsWith("css_"), "表名应以 css_ 开头: " + table);
            Set<String> columns = new HashSet<>(jdbcTemplate.queryForList(
                    "SELECT LOWER(column_name) FROM information_schema.columns "
                            + "WHERE table_schema = DATABASE() AND table_name = ?", String.class, table));
            assertTrue(columns.contains("id"), table + " 缺少主键 id");
            assertTrue(columns.contains("create_time"), table + " 缺少 create_time");
            assertTrue(columns.contains("update_time"), table + " 缺少 update_time");
        }
    }

    @Test
    void seedSubjectChineseExistsEnabledWithSortOne() {
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_subject WHERE name = '语文' AND enabled = 1 AND sort_order = 1", Integer.class));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM css_subject", Integer.class));
        String name = jdbcTemplate.queryForObject("SELECT name FROM css_subject ORDER BY id LIMIT 1", String.class);
        assertEquals("语文", name);
    }

    @Test
    void seedDictionaryItemsExist() {
        assertEquals(12, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_dict_item WHERE dict_type = 'grade' AND enabled = 1", Integer.class));
        assertEquals(4, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_dict_item WHERE dict_type = 'attendance_reason' AND enabled = 1", Integer.class));
    }

    @Test
    void seedRegionsExist() {
        assertEquals(34, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_region WHERE level = 1", Integer.class));
        assertEquals(365, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_region WHERE level = 2", Integer.class));
        assertEquals(3241, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_region WHERE level = 3", Integer.class));
    }

    @Test
    void seedDefaultSlotsExist() {
        assertEquals(6, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM css_default_slot", Integer.class));
    }

    @Test
    void agentRunToolRouteJsonColumnIsNullableTextAfterContextJson() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT data_type, is_nullable, column_default, ordinal_position "
                        + "FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND table_name = 'css_agent_run' AND column_name = 'tool_route_json'");
        assertEquals(1, rows.size(), "css_agent_run 应恰存在 1 列 tool_route_json");
        Map<String, Object> column = rows.get(0);
        assertEquals("text", String.valueOf(column.get("data_type")).toLowerCase(Locale.ROOT),
                "tool_route_json 应为可空 TEXT 列（design D2 指定 TEXT，不用 JSON 类型）");
        assertEquals("YES", String.valueOf(column.get("is_nullable")).toUpperCase(Locale.ROOT),
                "tool_route_json 应为可空列");
        assertNull(column.get("column_default"), "tool_route_json 默认值应为 NULL");
        Integer expectedPosition = jdbcTemplate.queryForObject(
                "SELECT ordinal_position + 1 FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND table_name = 'css_agent_run' AND column_name = 'context_json'",
                Integer.class);
        assertEquals(expectedPosition.intValue(), ((Number) column.get("ordinal_position")).intValue(),
                "tool_route_json 应位于 context_json 的紧邻后一位");
    }

    @Test
    void agentRunToolRouteJsonHasNoDedicatedIndex() {
        Integer indexColumns = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() "
                        + "AND table_name = 'css_agent_run' AND column_name = 'tool_route_json'",
                Integer.class);
        assertEquals(0, indexColumns, "按设计 DDL，tool_route_json 不建任何索引（无过滤查询需求）");
    }

    @Test
    void insertWithoutToolRouteLeavesColumnNull() {
        long teacherId = 940001L;
        long conversationId = 940001L;
        String clientRequestId = "migration-test-run-without-tool-route";
        try {
            jdbcTemplate.update("INSERT INTO css_agent_run "
                            + "(conversation_id, teacher_id, area, status, client_request_id, "
                            + "prompt_version, tool_schema_version) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    conversationId, teacherId, "admin", "COMPLETED", clientRequestId,
                    "migration-test-prompt", "migration-test-tool-schema");
            List<String> values = jdbcTemplate.queryForList(
                    "SELECT tool_route_json FROM css_agent_run WHERE teacher_id = ? AND client_request_id = ?",
                    String.class, teacherId, clientRequestId);
            assertEquals(1, values.size(), "插入应恰写入 1 行 css_agent_run");
            assertNull(values.get(0), "不写 tool_route_json 时该列应保持 NULL");
        } finally {
            jdbcTemplate.update("DELETE FROM css_agent_run WHERE teacher_id = ? AND client_request_id = ?",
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
        List<String> collations = jdbcTemplate.queryForList(
                "SELECT DISTINCT table_collation FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name IN ("
                        + TABLES.stream().map(t -> "?").collect(Collectors.joining(",")) + ")",
                String.class, TABLES.toArray());
        assertEquals(List.of("utf8mb4_unicode_ci"), collations);
    }
}
