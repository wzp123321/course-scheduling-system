package com.css;

import com.css.support.AbstractApiTest;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Flyway 重跑补测：迁移已全部应用后再次 migrate 应为空操作，不重复建表/插种子，历史表不变。
 */
class MigrationRerunTest extends AbstractApiTest {

    @Autowired
    private Flyway flyway;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void rerunningFlywayMigrateIsNoOpAndSchemaHistoryStable() {
        Integer historyBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history", Integer.class);
        assertNotNull(historyBefore);
        assertEquals(3, historyBefore);

        MigrateResult first = flyway.migrate();
        assertEquals(0, first.migrationsExecuted, "已迁移库再次 migrate 不应执行任何脚本");
        MigrateResult second = flyway.migrate();
        assertEquals(0, second.migrationsExecuted);

        Integer historyAfter = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history", Integer.class);
        assertEquals(historyBefore, historyAfter, "重跑不得重复写入 flyway_schema_history");
        assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM subject WHERE name = '语文'",
                Integer.class), "种子数据不得重复插入");

        MigrationInfo current = flyway.info().current();
        assertNotNull(current, "应存在当前版本");
        assertNotNull(current.getVersion());
        assertEquals("3", current.getVersion().getVersion());
        assertEquals(0, flyway.info().pending().length, "不应存在待执行迁移");
    }
}
