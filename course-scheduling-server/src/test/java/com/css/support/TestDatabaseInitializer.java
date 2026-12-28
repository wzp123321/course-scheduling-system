package com.css.support;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * 测试库初始化：在 Spring 容器刷新前清空测试库全部表，再按文件名顺序执行 classpath:db/v1.0/*.sql。
 */
public class TestDatabaseInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    public static final String SCHEMA_LOCATION = "classpath*:db/v1.0/*.sql";

    @Override
    public void initialize(ConfigurableApplicationContext applicationContext) {
        Environment env = applicationContext.getEnvironment();
        String url = env.getRequiredProperty("spring.datasource.url");
        String username = env.getRequiredProperty("spring.datasource.username");
        String password = env.getRequiredProperty("spring.datasource.password");
        try (Connection connection = DriverManager.getConnection(url, username, password)) {
            dropAllTables(connection);
            Resource[] resources = new PathMatchingResourcePatternResolver().getResources(SCHEMA_LOCATION);
            Arrays.sort(resources, Comparator.comparing(r -> r.getFilename() == null ? "" : r.getFilename()));
            for (Resource resource : resources) {
                ScriptUtils.executeSqlScript(connection, new EncodedResource(resource, StandardCharsets.UTF_8));
            }
            seedTestTeachers(connection);
        } catch (Exception ex) {
            throw new IllegalStateException("测试库初始化失败: " + url, ex);
        }
    }

    /**
     * 安全基座在 JWT 解析后校验账号存在与令牌版本；测试夹具常以固定 teacherId 伪造令牌，
     * 这里预置对应教师记录以保证真实校验链路生效（不占用测试用真实手机号）。
     */
    private static void seedTestTeachers(Connection connection) throws Exception {
        String sql = "INSERT IGNORE INTO css_teacher (id, phone, password_hash, name, city, profile_completed, token_version) "
                + "VALUES (?, ?, ?, ?, ?, 1, 0)";
        try (java.sql.PreparedStatement ps = connection.prepareStatement(sql)) {
            for (long id = 1; id <= 1000; id++) {
                addTeacher(ps, id);
            }
            for (long id : new long[]{9001L, 9002L, 940001L, 950001L, 970001L, 970002L,
                    970011L, 970021L, 971001L, 980001L, 980002L, 980011L, 980021L, 990001L}) {
                addTeacher(ps, id);
            }
            ps.executeBatch();
        }
    }

    private static void addTeacher(java.sql.PreparedStatement ps, long id) throws Exception {
        ps.setLong(1, id);
        ps.setString(2, "tester-" + id);
        ps.setString(3, "$2a$10$abcdefghijklmnopqrstuvABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789");
        ps.setString(4, "测试教师" + id);
        ps.setString(5, "测试城市");
        ps.addBatch();
    }

    private static void dropAllTables(Connection connection) throws Exception {
        List<String> tables = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SHOW TABLES")) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET FOREIGN_KEY_CHECKS = 0");
            for (String table : tables) {
                statement.execute("DROP TABLE IF EXISTS `" + table + "`");
            }
            statement.execute("SET FOREIGN_KEY_CHECKS = 1");
        }
    }
}
