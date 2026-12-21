package com.css.support;

import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * 测试库迁移策略：每次测试上下文启动时 Flyway clean + migrate，保证可重复运行。
 */
@TestConfiguration(proxyBeanMethods = false)
public class CleanMigrateFlywayConfig {

    @Bean
    public FlywayMigrationStrategy cleanMigrateStrategy() {
        return flyway -> {
            flyway.clean();
            flyway.migrate();
        };
    }
}
