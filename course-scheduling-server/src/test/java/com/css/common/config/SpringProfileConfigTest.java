package com.css.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.yaml.snakeyaml.Yaml;

/**
 * 环境 profile 配置约束：公共配置不包含环境专属的数据库 / JWT / 上传目录；
 * dev 提供本机默认值；test 指向独立测试库并使用独立的 APP_AGENT_TEST_*；
 * prod 只引用无默认值的环境变量；教师助手连接配置按 profile 拆分。
 */
class SpringProfileConfigTest {

    @Test
    void applicationYmlKeepsOnlyEnvironmentIndependentConfig() {
        Map<String, Object> root = load("application.yml");
        Map<String, Object> datasource = map(map(root, "spring"), "datasource");
        assertThat(datasource).containsEntry("driver-class-name", "com.mysql.cj.jdbc.Driver");
        assertThat(datasource).doesNotContainKeys("url", "username", "password");

        Map<String, Object> app = map(root, "app");
        assertThat(map(app, "jwt")).doesNotContainKey("secret");
        assertThat(map(app, "upload")).doesNotContainKey("dir");
        // 教师助手连接配置不在公共 application.yml 中，只保留与 env 无关的调优参数
        assertThat(map(app, "agent")).doesNotContainKeys(
                "enabled", "base-url", "api-key", "model", "allowed-base-urls");
        assertThat(map(app, "agent")).containsKey("max-steps");
    }

    @Test
    void noExplicitProfileFallsBackToProdFailFast() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .run(context -> assertThat(context.getEnvironment().getDefaultProfiles()).containsExactly("prod"));
        Map<String, Object> root = load("application.yml");
        assertThat(map(root, "spring").get("profiles")).isEqualTo(Map.of("default", "prod"));
        // 公网部署必须信任本机反代还原真实 IP
        Map<String, Object> server = map(root, "server");
        assertThat(server.get("forward-headers-strategy")).isEqualTo("native");
        assertThat(server.get("tomcat")).isNotNull();
    }

    @Test
    void devProfileProvidesLocalDefaultsOverridableByEnvironment() {
        Map<String, Object> root = load("application-dev.yml");
        Map<String, Object> datasource = map(map(root, "spring"), "datasource");
        assertThat((String) datasource.get("url"))
                .startsWith("${SPRING_DATASOURCE_URL:")
                .contains("jdbc:mysql://127.0.0.1:3306/course_scheduling");
        assertThat(datasource.get("username")).isEqualTo("${SPRING_DATASOURCE_USERNAME:root}");
        assertThat(datasource.get("password")).isEqualTo("${SPRING_DATASOURCE_PASSWORD:123456}");

        Map<String, Object> app = map(root, "app");
        assertThat((String) map(app, "jwt").get("secret")).startsWith("${APP_JWT_SECRET:");
        assertThat(map(app, "upload").get("dir")).isEqualTo("${APP_UPLOAD_DIR:./data/uploads}");
        Map<String, Object> agent = map(app, "agent");
        assertThat(agent.get("enabled")).isEqualTo("${APP_AGENT_ENABLED:false}");
        assertThat(agent.get("base-url")).isEqualTo("${APP_AGENT_BASE_URL:}");
        assertThat(agent.get("api-key")).isEqualTo("${APP_AGENT_API_KEY:}");
        assertThat(agent.get("model")).isEqualTo("${APP_AGENT_MODEL:}");
        assertThat(agent.get("allowed-base-urls")).isEqualTo("${APP_AGENT_ALLOWED_BASE_URLS:}");
    }

    @Test
    void testProfileStillTargetsIsolatedTestDatabase() {
        Map<String, Object> root = load("application-test.yml");
        Map<String, Object> datasource = map(map(root, "spring"), "datasource");
        assertThat((String) datasource.get("url")).contains("jdbc:mysql://127.0.0.1:3306/course_scheduling_test?");
        Map<String, Object> agent = map(map(root, "app"), "agent");
        assertThat(agent.get("enabled")).isEqualTo("${APP_AGENT_TEST_ENABLED:false}");
        assertThat(agent.get("base-url")).isEqualTo("${APP_AGENT_TEST_BASE_URL:}");
        assertThat(agent.get("api-key")).isEqualTo("${APP_AGENT_TEST_API_KEY:}");
        assertThat(agent.get("model")).isEqualTo("${APP_AGENT_TEST_MODEL:}");
        assertThat(agent.get("allowed-base-urls")).isEqualTo("${APP_AGENT_TEST_ALLOWED_BASE_URLS:}");
    }

    @Test
    void prodProfileHasNoDefaultsAndRequiresEveryEnvironmentVariable() {
        String raw = read("application-prod.yml");
        assertThat(raw).doesNotContain("123456");
        assertThat(raw).doesNotContain("change-me");
        assertThat(raw).doesNotContain("127.0.0.1");

        Map<String, Object> root = load("application-prod.yml");
        Map<String, Object> datasource = map(map(root, "spring"), "datasource");
        assertThat(datasource.get("url")).isEqualTo("${SPRING_DATASOURCE_URL}");
        assertThat(datasource.get("username")).isEqualTo("${SPRING_DATASOURCE_USERNAME}");
        assertThat(datasource.get("password")).isEqualTo("${SPRING_DATASOURCE_PASSWORD}");

        Map<String, Object> app = map(root, "app");
        assertThat(map(app, "jwt").get("secret")).isEqualTo("${APP_JWT_SECRET}");
        assertThat(map(app, "upload").get("dir")).isEqualTo("${APP_UPLOAD_DIR}");
        Map<String, Object> agent = map(app, "agent");
        assertThat(agent.get("enabled")).isEqualTo("${APP_AGENT_ENABLED:false}");
        assertThat(agent.get("base-url")).isEqualTo("${APP_AGENT_BASE_URL:}");
        assertThat(agent.get("api-key")).isEqualTo("${APP_AGENT_API_KEY:}");
        assertThat(agent.get("model")).isEqualTo("${APP_AGENT_MODEL:}");
        assertThat(agent.get("allowed-base-urls")).isEqualTo("${APP_AGENT_ALLOWED_BASE_URLS:}");
    }

    private static String read(String resource) {
        try (InputStream in = SpringProfileConfigTest.class.getResourceAsStream("/" + resource)) {
            assertThat(in).as("classpath resource /%s", resource).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> load(String resource) {
        Object loaded = new Yaml().load(read(resource));
        assertThat(loaded).as("yaml root of %s", resource).isInstanceOf(Map.class);
        return (Map<String, Object>) loaded;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Map<String, Object> parent, String key) {
        Object value = parent.get(key);
        assertThat(value).as("yaml section %s", key).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
