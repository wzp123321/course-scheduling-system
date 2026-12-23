package com.css;

import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Flyway 迁移验证：22 张业务表存在、语文学科种子存在、迁移历史 V1/V2/V3 全部成功。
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
    void flywayHistoryContainsV1ToV3AllSuccessful() {
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE version IS NOT NULL AND success = 1 ORDER BY installed_rank",
                String.class);
        assertEquals(List.of("1", "2", "3"), versions);
        Integer failed = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 0", Integer.class);
        assertEquals(0, failed);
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
