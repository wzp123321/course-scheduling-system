package com.css.agent;

import com.css.agent.config.AgentProperties;
import com.css.agent.tool.AgentToolRouteMode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AgentProperties 配置绑定（tasks 1.2）：默认关闭、默认值、application.yml 键名、
 * APP_AGENT_* 环境变量覆盖（含白名单逗号分隔），且密钥不进入 toString/原因码。
 */
class AgentPropertiesBindingTest {

    private static final String TEST_SECRET = "sk-w1-binding-test-secret-never-log";

    /** 这些连接配置属于环境专属配置，按 profile 放在 application-{dev,test,prod}.yml。 */
    private static final Set<String> PROFILE_AGENT_CONNECTION_KEYS = Set.of(
            "enabled", "base-url", "api-key", "model", "allowed-base-urls");

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfig.class);

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AgentProperties.class)
    static class PropertiesConfig {
    }

    @Test
    void classDefaultsBindWhenNoPropertiesAreSupplied() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            AgentProperties properties = context.getBean(AgentProperties.class);
            assertDefaults(properties);
            assertEquals("", properties.getApiKey());
            assertFalse(properties.isModelConfigured());
            assertEquals(AgentProperties.REASON_MODEL_CONFIG_INCOMPLETE, properties.modelConfigIssue());
        });
    }

    @Test
    void applicationYamlBindsAllDefaultsAndListsEveryPropertyKey() throws Exception {
        runner.withInitializer(new ConfigDataApplicationContextInitializer()).run(context -> {
            assertThat(context).hasNotFailed();
            AgentProperties properties = context.getBean(AgentProperties.class);
            assertDefaults(properties);
            assertEquals("", properties.getApiKey());
            assertEquals(List.of(), properties.getAllowedBaseUrls());
        });

        try (InputStream in = getClass().getResourceAsStream("/application.yml")) {
            assertThat(in).isNotNull();
            String yaml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            for (Field field : AgentProperties.class.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                    continue;
                }
                String key = camelToKebab(field.getName());
                if (PROFILE_AGENT_CONNECTION_KEYS.contains(key)) {
                    continue;
                }
                assertTrue(yaml.contains("\n    " + key + ":"),
                        "application.yml 的 app.agent 段缺少配置键: " + key);
            }
            assertFalse(yaml.contains("api-key:"), "连接密钥配置不得留在公共 application.yml");
            assertFalse(yaml.contains(TEST_SECRET));
        }

        for (String profile : List.of("dev", "test", "prod")) {
            String yaml = readResource("application-" + profile + ".yml");
            for (String key : PROFILE_AGENT_CONNECTION_KEYS) {
                assertTrue(yaml.contains("\n    " + key + ":"),
                        "application-" + profile + ".yml 的 app.agent 段缺少配置键: " + key);
            }
            assertFalse(yaml.contains(TEST_SECRET));
        }
        assertTrue(readResource("application-dev.yml").contains("api-key: \"${APP_AGENT_API_KEY:}\""));
        assertTrue(readResource("application-prod.yml").contains("api-key: \"${APP_AGENT_API_KEY:}\""));
        assertTrue(readResource("application-test.yml").contains("api-key: \"${APP_AGENT_TEST_API_KEY:}\""));
    }

    @Test
    void environmentVariablesOverrideEveryAgentProperty() {
        Map<String, Object> env = new LinkedHashMap<>();
        env.put("APP_AGENT_ENABLED", "true");
        env.put("APP_AGENT_BASE_URL", "https://api.example.com/v1/");
        env.put("APP_AGENT_API_KEY", TEST_SECRET);
        env.put("APP_AGENT_MODEL", "fake-model");
        env.put("APP_AGENT_ALLOWED_BASE_URLS", "https://api.example.com/v1,https://backup.example.com/v1");
        env.put("APP_AGENT_CONNECT_TIMEOUT_MS", "1500");
        env.put("APP_AGENT_MODEL_TIMEOUT_MS", "12000");
        env.put("APP_AGENT_MAX_STEPS", "3");
        env.put("APP_AGENT_MAX_RUN_SECONDS", "45");
        env.put("APP_AGENT_MAX_OUTPUT_TOKENS", "256");
        env.put("APP_AGENT_TEMPERATURE", "0.7");
        env.put("APP_AGENT_MAX_RETRIES", "2");
        env.put("APP_AGENT_RETRY_BACKOFF_MS", "100");
        env.put("APP_AGENT_CIRCUIT_FAILURE_THRESHOLD", "4");
        env.put("APP_AGENT_CIRCUIT_OPEN_SECONDS", "30");
        env.put("APP_AGENT_ACTION_TTL_SECONDS", "120");
        env.put("APP_AGENT_RETENTION_DAYS", "7");
        env.put("APP_AGENT_DAILY_RUN_QUOTA", "20");
        env.put("APP_AGENT_DAILY_TOKEN_QUOTA", "10000");
        env.put("APP_AGENT_MAX_CONCURRENT_RUNS_PER_TEACHER", "2");
        env.put("APP_AGENT_MAX_CONCURRENT_RUNS", "2");
        env.put("APP_AGENT_RUN_QUEUE_CAPACITY", "5");
        env.put("APP_AGENT_MAX_SSE_SUBSCRIBERS_PER_RUN", "1");
        env.put("APP_AGENT_SSE_TIMEOUT_MS", "60000");
        env.put("APP_AGENT_HEARTBEAT_MS", "5000");
        env.put("APP_AGENT_EXPIRY_SCAN_MS", "10000");
        env.put("APP_AGENT_MAX_MESSAGE_CHARS", "2000");
        env.put("APP_AGENT_HISTORY_RECENT_MESSAGES", "5");
        env.put("APP_AGENT_HISTORY_TRIGGER_MESSAGES", "10");
        env.put("APP_AGENT_HISTORY_MAX_CHARS", "8000");
        env.put("APP_AGENT_HISTORY_MESSAGE_MAX_CHARS", "1000");
        env.put("APP_AGENT_SUMMARY_MAX_CHARS", "500");
        env.put("APP_AGENT_SUMMARY_MAX_TOKENS", "128");
        env.put("APP_AGENT_SUMMARY_MAX_CALLS_PER_RUN", "1");
        env.put("APP_AGENT_SUMMARY_CHUNK_MESSAGES", "8");
        env.put("APP_AGENT_SUMMARY_INPUT_MAX_CHARS", "4000");
        env.put("APP_AGENT_MAX_TOOL_CALLS_PER_MODEL_RESPONSE", "3");
        env.put("APP_AGENT_MAX_TOOL_CALLS_PER_RUN", "9");
        env.put("APP_AGENT_TOOL_RESULT_MAX_CHARS", "3000");
        env.put("APP_AGENT_TOOL_RESULT_MAX_ITEMS", "7");
        env.put("APP_AGENT_MAX_GUIDE_LINKS", "7");
        env.put("APP_AGENT_TOOL_ROUTING_MODE", "full");
        env.put("APP_AGENT_TOOL_ROUTE_MAX_EXPANSIONS", "1");
        env.put("APP_AGENT_CLARIFICATION_TTL_SECONDS", "120");
        env.put("APP_AGENT_CLARIFICATION_MAX_TURNS", "3");
        env.put("APP_AGENT_PROMPT_VERSION", "teacher-agent-test-v2");
        env.put("APP_AGENT_SUMMARY_PROMPT_VERSION", "teacher-agent-summary-test-v2");
        env.put("APP_AGENT_TOOL_SCHEMA_VERSION", "teacher-tools-test-v2");
        env.put("APP_AGENT_PREVIEW_SCHEMA_VERSION", "agent-preview-test-v2");

        runner.withInitializer(context -> context.getEnvironment().getPropertySources()
                        .addFirst(new SystemEnvironmentPropertySource("w1-test-env", env)))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    AgentProperties properties = context.getBean(AgentProperties.class);
                    assertTrue(properties.isEnabled());
                    assertEquals("https://api.example.com/v1/", properties.getBaseUrl());
                    assertEquals("https://api.example.com/v1", properties.normalizedBaseUrl());
                    assertEquals(TEST_SECRET, properties.getApiKey());
                    assertEquals("fake-model", properties.getModel());
                    assertEquals(List.of("https://api.example.com/v1", "https://backup.example.com/v1"),
                            properties.getAllowedBaseUrls());
                    assertEquals(1500, properties.getConnectTimeoutMs());
                    assertEquals(12000, properties.getModelTimeoutMs());
                    assertEquals(3, properties.getMaxSteps());
                    assertEquals(45, properties.getMaxRunSeconds());
                    assertEquals(256, properties.getMaxOutputTokens());
                    assertEquals(0.7, properties.getTemperature(), 0.000001);
                    assertEquals(2, properties.getMaxRetries());
                    assertEquals(100, properties.getRetryBackoffMs());
                    assertEquals(4, properties.getCircuitFailureThreshold());
                    assertEquals(30, properties.getCircuitOpenSeconds());
                    assertEquals(120, properties.getActionTtlSeconds());
                    assertEquals(7, properties.getRetentionDays());
                    assertEquals(20, properties.getDailyRunQuota());
                    assertEquals(10000, properties.getDailyTokenQuota());
                    assertEquals(2, properties.getMaxConcurrentRunsPerTeacher());
                    assertEquals(2, properties.getMaxConcurrentRuns());
                    assertEquals(5, properties.getRunQueueCapacity());
                    assertEquals(1, properties.getMaxSseSubscribersPerRun());
                    assertEquals(60000, properties.getSseTimeoutMs());
                    assertEquals(5000, properties.getHeartbeatMs());
                    assertEquals(10000, properties.getExpiryScanMs());
                    assertEquals(2000, properties.getMaxMessageChars());
                    assertEquals(5, properties.getHistoryRecentMessages());
                    assertEquals(10, properties.getHistoryTriggerMessages());
                    assertEquals(8000, properties.getHistoryMaxChars());
                    assertEquals(1000, properties.getHistoryMessageMaxChars());
                    assertEquals(500, properties.getSummaryMaxChars());
                    assertEquals(128, properties.getSummaryMaxTokens());
                    assertEquals(1, properties.getSummaryMaxCallsPerRun());
                    assertEquals(8, properties.getSummaryChunkMessages());
                    assertEquals(4000, properties.getSummaryInputMaxChars());
                    assertEquals(3, properties.getMaxToolCallsPerModelResponse());
                    assertEquals(9, properties.getMaxToolCallsPerRun());
                    assertEquals(3000, properties.getToolResultMaxChars());
                    assertEquals(7, properties.getToolResultMaxItems());
                    assertEquals(7, properties.getMaxGuideLinks());
                    assertEquals(AgentToolRouteMode.FULL, properties.getToolRoutingMode());
                    assertEquals(1, properties.getToolRouteMaxExpansions());
                    assertEquals(120, properties.getClarificationTtlSeconds());
                    assertEquals(3, properties.getClarificationMaxTurns());
                    assertEquals("teacher-agent-test-v2", properties.getPromptVersion());
                    assertEquals("teacher-agent-summary-test-v2", properties.getSummaryPromptVersion());
                    assertEquals("teacher-tools-test-v2", properties.getToolSchemaVersion());
                    assertEquals("agent-preview-test-v2", properties.getPreviewSchemaVersion());

                    assertNull(properties.modelConfigIssue());
                    assertTrue(properties.isModelConfigured());
                    assertFalse(properties.toString().contains(TEST_SECRET), "toString 不得包含 API 密钥");
                    assertFalse(properties.toString().contains("apiKey"), "toString 不应输出密钥字段");
                });
    }

    @Test
    void routingAndClarificationDefaultsBindWhenNoPropertiesAreSupplied() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            AgentProperties properties = context.getBean(AgentProperties.class);
            assertEquals(AgentToolRouteMode.SELECTIVE, properties.getToolRoutingMode());
            assertEquals(2, properties.getToolRouteMaxExpansions());
            assertEquals(600, properties.getClarificationTtlSeconds());
            assertEquals(1, properties.getClarificationMaxTurns());
        });
    }

    @Test
    void routingModeBindsFullAndSelectiveCaseInsensitive() {
        for (String value : List.of("full", "FULL", "Full")) {
            runner.withPropertyValues("app.agent.tool-routing-mode=" + value).run(context -> {
                assertThat(context).hasNotFailed();
                assertEquals(AgentToolRouteMode.FULL, context.getBean(AgentProperties.class).getToolRoutingMode(), value);
            });
        }
        for (String value : List.of("selective", "SELECTIVE", "Selective")) {
            runner.withPropertyValues("app.agent.tool-routing-mode=" + value).run(context -> {
                assertThat(context).hasNotFailed();
                assertEquals(AgentToolRouteMode.SELECTIVE, context.getBean(AgentProperties.class).getToolRoutingMode(),
                        value);
            });
        }
    }

    @Test
    void invalidRoutingModeFailsBinding() {
        runner.withPropertyValues("app.agent.tool-routing-mode=unknown-mode").run(context ->
                assertThat(context).hasFailed());
    }

    @Test
    void relaxedKebabKeysBindRoutingAndClarificationProperties() {
        // 与 application.yml 中的 kebab-case 键名一致，验证宽松绑定与取值生效
        runner.withPropertyValues(
                        "app.agent.tool-routing-mode=full",
                        "app.agent.tool-route-max-expansions=1",
                        "app.agent.clarification-ttl-seconds=900",
                        "app.agent.clarification-max-turns=3")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    AgentProperties properties = context.getBean(AgentProperties.class);
                    assertEquals(AgentToolRouteMode.FULL, properties.getToolRoutingMode());
                    assertEquals(1, properties.getToolRouteMaxExpansions());
                    assertEquals(900, properties.getClarificationTtlSeconds());
                    assertEquals(3, properties.getClarificationMaxTurns());
                });
    }

    @Test
    void profileYamlBindsAgentConnectionFromProfileScopedEnvironment() {
        // dev / prod 使用 APP_AGENT_*，test 使用独立的 APP_AGENT_TEST_*
        assertProfileBinding("dev", "APP_AGENT_");
        assertProfileBinding("test", "APP_AGENT_TEST_");
        assertProfileBinding("prod", "APP_AGENT_");
    }

    private void assertProfileBinding(String profile, String envPrefix) {
        Map<String, Object> env = new LinkedHashMap<>();
        env.put(envPrefix + "ENABLED", "true");
        env.put(envPrefix + "BASE_URL", "https://api.example.com/v1");
        env.put(envPrefix + "API_KEY", TEST_SECRET);
        env.put(envPrefix + "MODEL", "fake-model");
        env.put(envPrefix + "ALLOWED_BASE_URLS", "https://api.example.com/v1");

        runner
                .withInitializer(context -> context.getEnvironment().setActiveProfiles(profile))
                .withInitializer(context -> context.getEnvironment().getPropertySources()
                        .addFirst(new SystemEnvironmentPropertySource("w1-" + profile + "-env", env)))
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    AgentProperties properties = context.getBean(AgentProperties.class);
                    assertTrue(properties.isEnabled(), profile + " profile 未读取开关");
                    assertEquals("https://api.example.com/v1", properties.getBaseUrl(), profile);
                    assertEquals(TEST_SECRET, properties.getApiKey(), profile);
                    assertEquals("fake-model", properties.getModel(), profile);
                    assertEquals(List.of("https://api.example.com/v1"), properties.getAllowedBaseUrls(), profile);
                    assertNull(properties.modelConfigIssue(), profile);
                });
    }

    private static void assertDefaults(AgentProperties properties) {
        assertFalse(properties.isEnabled());
        assertEquals("", properties.getBaseUrl());
        assertEquals("", properties.getModel());
        assertEquals(List.of(), properties.getAllowedBaseUrls());
        assertEquals(5000, properties.getConnectTimeoutMs());
        assertEquals(30000, properties.getModelTimeoutMs());
        assertEquals(8, properties.getMaxSteps());
        assertEquals(90, properties.getMaxRunSeconds());
        assertEquals(1024, properties.getMaxOutputTokens());
        assertEquals(0.2, properties.getTemperature(), 0.000001);
        assertEquals(1, properties.getMaxRetries());
        assertEquals(300, properties.getRetryBackoffMs());
        assertEquals(5, properties.getCircuitFailureThreshold());
        assertEquals(60, properties.getCircuitOpenSeconds());
        assertEquals(600, properties.getActionTtlSeconds());
        assertEquals(30, properties.getRetentionDays());
        assertEquals(100, properties.getDailyRunQuota());
        assertEquals(200000, properties.getDailyTokenQuota());
        assertEquals(1, properties.getMaxConcurrentRunsPerTeacher());
        assertEquals(4, properties.getMaxConcurrentRuns());
        assertEquals(20, properties.getRunQueueCapacity());
        assertEquals(3, properties.getMaxSseSubscribersPerRun());
        assertEquals(180000, properties.getSseTimeoutMs());
        assertEquals(15000, properties.getHeartbeatMs());
        assertEquals(60000, properties.getExpiryScanMs());
        assertEquals(4000, properties.getMaxMessageChars());
        assertEquals(12, properties.getHistoryRecentMessages());
        assertEquals(30, properties.getHistoryTriggerMessages());
        assertEquals(24000, properties.getHistoryMaxChars());
        assertEquals(4000, properties.getHistoryMessageMaxChars());
        assertEquals(2000, properties.getSummaryMaxChars());
        assertEquals(512, properties.getSummaryMaxTokens());
        assertEquals(2, properties.getSummaryMaxCallsPerRun());
        assertEquals(40, properties.getSummaryChunkMessages());
        assertEquals(16000, properties.getSummaryInputMaxChars());
        assertEquals(8, properties.getMaxToolCallsPerModelResponse());
        assertEquals(24, properties.getMaxToolCallsPerRun());
        assertEquals(12000, properties.getToolResultMaxChars());
        assertEquals(30, properties.getToolResultMaxItems());
        assertEquals(50, properties.getMaxGuideLinks());
        assertEquals(AgentToolRouteMode.SELECTIVE, properties.getToolRoutingMode());
        assertEquals(2, properties.getToolRouteMaxExpansions());
        assertEquals(600, properties.getClarificationTtlSeconds());
        assertEquals(1, properties.getClarificationMaxTurns());
        // 提示词/工具 schema 版本留空即内容派生，默认不再写死字面量
        assertEquals("", properties.getPromptVersion());
        assertEquals("teacher-agent-summary-v1", properties.getSummaryPromptVersion());
        assertEquals("", properties.getToolSchemaVersion());
        assertEquals("agent-preview-v1", properties.getPreviewSchemaVersion());
    }

    private static String camelToKebab(String name) {
        StringBuilder result = new StringBuilder();
        for (char c : name.toCharArray()) {
            if (Character.isUpperCase(c)) {
                result.append('-').append(Character.toLowerCase(c));
            } else {
                result.append(c);
            }
        }
        return result.toString();
    }

    private static String readResource(String resource) throws Exception {
        try (InputStream in = AgentPropertiesBindingTest.class.getResourceAsStream("/" + resource)) {
            assertThat(in).as("classpath resource /%s", resource).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
