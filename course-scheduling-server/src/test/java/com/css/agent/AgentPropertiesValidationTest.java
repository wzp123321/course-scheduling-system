package com.css.agent;

import com.css.agent.config.AgentProperties;
import com.css.agent.tool.AgentToolRouteMode;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AgentProperties 的启用前置校验（tasks 1.2）：
 * 缺少密钥/模型/baseUrl 或端点不在白名单时不可调用模型；模拟 URL 归一化与白名单精确匹配。
 */
class AgentPropertiesValidationTest {

    private static final String SECRET = "sk-w1-validation-test-secret";
    private static final String BASE_URL = "https://api.example.com/v1";
    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void defaultPropertiesAreDisabledAndModelNotConfigured() {
        AgentProperties properties = new AgentProperties();
        assertFalse(properties.isEnabled());
        assertFalse(properties.isModelConfigured());
        assertEquals(AgentProperties.REASON_MODEL_CONFIG_INCOMPLETE, properties.modelConfigIssue());
        assertNull(properties.normalizedBaseUrl());
        assertTrue(properties.normalizedAllowedBaseUrls().isEmpty());
    }

    @Test
    void missingSecretModelOrBaseUrlKeepsModelNotConfigured() {
        AgentProperties properties = validProperties();
        assertTrue(properties.isModelConfigured());
        assertNull(properties.modelConfigIssue());

        properties.setApiKey("");
        assertEquals(AgentProperties.REASON_MODEL_CONFIG_INCOMPLETE, properties.modelConfigIssue());
        properties.setApiKey("   ");
        assertFalse(properties.isModelConfigured());

        AgentProperties withoutModel = validProperties();
        withoutModel.setModel("");
        assertEquals(AgentProperties.REASON_MODEL_CONFIG_INCOMPLETE, withoutModel.modelConfigIssue());

        AgentProperties withoutBaseUrl = validProperties();
        withoutBaseUrl.setBaseUrl("");
        assertEquals(AgentProperties.REASON_MODEL_CONFIG_INCOMPLETE, withoutBaseUrl.modelConfigIssue());
    }

    @Test
    void endpointOutsideWhitelistIsRejectedWithoutEchoingUrlOrSecret() {
        AgentProperties properties = validProperties();
        properties.setBaseUrl("https://untrusted.example.com/v1");
        assertEquals(AgentProperties.REASON_ENDPOINT_NOT_ALLOWED, properties.modelConfigIssue());
        assertFalse(properties.isModelConfigured());
        assertFalse(properties.modelConfigIssue().contains(SECRET));
        assertFalse(properties.modelConfigIssue().contains("untrusted.example.com"));

        // 前缀相同但路径/端口不同也不能通过精确白名单
        properties.setBaseUrl("https://api.example.com/v10");
        assertEquals(AgentProperties.REASON_ENDPOINT_NOT_ALLOWED, properties.modelConfigIssue());
        properties.setBaseUrl("https://api.example.com:9443/v1");
        assertEquals(AgentProperties.REASON_ENDPOINT_NOT_ALLOWED, properties.modelConfigIssue());

        properties.setAllowedBaseUrls(List.of());
        assertEquals(AgentProperties.REASON_ENDPOINT_NOT_ALLOWED, properties.modelConfigIssue());
    }

    @Test
    void malformedOrUnsafeBaseUrlsAreIncomplete() {
        List<String> invalid = List.of(
                "not-a-url",
                "ftp://api.example.com/v1",
                "https://user:password@api.example.com/v1",
                "https://api.example.com/v1?x=1",
                "https://api.example.com/v1#fragment",
                "https://api.example.com:0/v1",
                "https://api.example.com:70000/v1",
                "https:///v1");
        for (String url : invalid) {
            assertNull(AgentProperties.normalizeBaseUrl(url), "应拒绝非法端点: " + url);
            AgentProperties properties = validProperties();
            properties.setBaseUrl(url);
            assertEquals(AgentProperties.REASON_MODEL_CONFIG_INCOMPLETE, properties.modelConfigIssue(),
                    "非法端点应按配置不完整处理: " + url);
        }
    }

    @Test
    void normalizationIgnoresCaseDefaultPortAndTrailingSlashesForExactMatch() {
        assertEquals("https://api.example.com/v1", AgentProperties.normalizeBaseUrl(" HTTPS://API.Example.com:443/v1/// "));
        assertEquals("http://api.example.com/v1", AgentProperties.normalizeBaseUrl("http://api.example.com:80/v1/"));
        assertEquals("https://api.example.com:8443/v1", AgentProperties.normalizeBaseUrl("https://api.example.com:8443/v1"));

        AgentProperties properties = validProperties();
        properties.setBaseUrl("HTTPS://API.EXAMPLE.COM:443/v1///");
        properties.setAllowedBaseUrls(List.of("https://api.example.com/v1/", " HTTPS://BACKUP.example.com:443/v1 "));
        assertTrue(properties.isModelConfigured());
        assertEquals(Set.of("https://api.example.com/v1", "https://backup.example.com/v1"),
                properties.normalizedAllowedBaseUrls());
    }

    @Test
    void routingAndClarificationDefaultsPassValidation() {
        AgentProperties properties = new AgentProperties();
        assertEquals(AgentToolRouteMode.SELECTIVE, properties.getToolRoutingMode());
        assertEquals(2, properties.getToolRouteMaxExpansions());
        assertEquals(600, properties.getClarificationTtlSeconds());
        assertEquals(1, properties.getClarificationMaxTurns());
        assertTrue(VALIDATOR.validate(properties).isEmpty());
    }

    @ParameterizedTest
    @CsvSource({
            "toolRouteMaxExpansions, -1",
            "toolRouteMaxExpansions, 3",
            "clarificationTtlSeconds, 0",
            "clarificationTtlSeconds, 86401",
            "clarificationMaxTurns, -1",
            "clarificationMaxTurns, 21"
    })
    void outOfRangeRoutingAndClarificationValuesFailValidation(String field, int value) {
        AgentProperties properties = new AgentProperties();
        switch (field) {
            case "toolRouteMaxExpansions" -> properties.setToolRouteMaxExpansions(value);
            case "clarificationTtlSeconds" -> properties.setClarificationTtlSeconds(value);
            case "clarificationMaxTurns" -> properties.setClarificationMaxTurns(value);
            default -> throw new IllegalArgumentException("未知字段: " + field);
        }
        Set<ConstraintViolation<AgentProperties>> violations = VALIDATOR.validate(properties);
        assertFalse(violations.isEmpty(), field + "=" + value + " 应触发校验失败");
        assertEquals(field, violations.iterator().next().getPropertyPath().toString());
    }

    @ParameterizedTest
    @CsvSource({
            "toolRouteMaxExpansions, 0",
            "toolRouteMaxExpansions, 2",
            "clarificationTtlSeconds, 1",
            "clarificationTtlSeconds, 86400",
            "clarificationMaxTurns, 0",
            "clarificationMaxTurns, 20"
    })
    void boundaryRoutingAndClarificationValuesPassValidation(String field, int value) {
        AgentProperties properties = new AgentProperties();
        switch (field) {
            case "toolRouteMaxExpansions" -> properties.setToolRouteMaxExpansions(value);
            case "clarificationTtlSeconds" -> properties.setClarificationTtlSeconds(value);
            case "clarificationMaxTurns" -> properties.setClarificationMaxTurns(value);
            default -> throw new IllegalArgumentException("未知字段: " + field);
        }
        assertTrue(VALIDATOR.validate(properties).isEmpty(), field + "=" + value + " 应通过校验");
    }

    @Test
    void toStringNeverContainsApiKey() {
        AgentProperties properties = validProperties();
        assertFalse(properties.toString().contains(SECRET));
        assertFalse(properties.toString().contains("apiKey"));
    }

    private static AgentProperties validProperties() {
        AgentProperties properties = new AgentProperties();
        properties.setEnabled(true);
        properties.setBaseUrl(BASE_URL);
        properties.setApiKey(SECRET);
        properties.setModel("fake-model");
        properties.setAllowedBaseUrls(List.of(BASE_URL));
        return properties;
    }
}
