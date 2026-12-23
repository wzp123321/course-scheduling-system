package com.css.agent.model;

import com.css.agent.config.AgentProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * tasks 2.1：OpenAI 兼容适配器的请求构造、文本/tool_calls/usage 解析与错误归一化；断言不泄漏密钥。
 */
class OpenAiCompatibleAgentModelClientTest {

    private static final String SECRET = "sk-w2-model-test-secret-123456";
    private static final String BASE_URL = "https://api.example.com/v1";
    private static final String ENDPOINT = BASE_URL + "/chat/completions";

    private AgentProperties properties;
    private MockRestServiceServer server;
    private OpenAiCompatibleAgentModelClient client;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        properties = validProperties();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new OpenAiCompatibleAgentModelClient(properties, mapper, builder.build());
    }

    @Test
    void parsesTextAndUsageAndSendsOnlyWhitelistedServerContext() {
        ObjectNode response = mapper.createObjectNode();
        ObjectNode choice = response.putArray("choices").addObject();
        choice.putObject("message").put("role", "assistant").put("content", "这是文本回答");
        choice.put("finish_reason", "stop");
        ObjectNode usage = response.putObject("usage");
        usage.put("prompt_tokens", 11);
        usage.put("completion_tokens", 7);
        usage.put("total_tokens", 18);

        server.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + SECRET))
                .andExpect(jsonPath("$.model").value("fake-model"))
                .andExpect(jsonPath("$.stream").value(false))
                .andExpect(jsonPath("$.max_tokens").value(256))
                .andExpect(jsonPath("$.messages[0].role").value("system"))
                .andExpect(jsonPath("$.messages[1].content").value("你好"))
                .andExpect(jsonPath("$.tools[0].function.name").value("student_search"))
                .andExpect(jsonPath("$.tool_choice").value("auto"))
                .andRespond(withSuccess(response.toString(), MediaType.APPLICATION_JSON));

        AgentModelResponse result = client.complete(request("你好"));

        assertEquals("这是文本回答", result.content());
        assertFalse(result.hasToolCalls());
        assertEquals("stop", result.finishReason());
        assertEquals(11, result.usage().promptTokens());
        assertEquals(7, result.usage().completionTokens());
        assertEquals(18, result.usage().totalTokens());
        server.verify();
    }

    @Test
    void parsesMultipleToolCallsAndCanonicalizesArgumentJson() {
        ObjectNode response = mapper.createObjectNode();
        ObjectNode message = response.putArray("choices").addObject().putObject("message");
        message.putNull("content");
        ArrayNode calls = message.putArray("tool_calls");
        ObjectNode call1 = calls.addObject();
        call1.put("id", "call_1");
        call1.put("type", "function");
        call1.putObject("function").put("name", "student_search").put("arguments", "{ \"name\": \"张\" }");
        ObjectNode call2 = calls.addObject();
        call2.put("id", "call_2");
        call2.put("type", "function");
        call2.putObject("function").put("name", "lesson_list").put("arguments", "{\"month\":\"2026-12\"}");

        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(response.toString(), MediaType.APPLICATION_JSON));

        AgentModelResponse result = client.complete(request("查找学生"));

        assertTrue(result.hasToolCalls());
        assertEquals(2, result.toolCalls().size());
        assertEquals("call_1", result.toolCalls().get(0).id());
        assertEquals("student_search", result.toolCalls().get(0).name());
        assertEquals("{\"name\":\"张\"}", result.toolCalls().get(0).argumentsJson());
        assertEquals("lesson_list", result.toolCalls().get(1).name());
        assertNull(result.usage());
    }

    @Test
    void emptyOrInvalidResponseIsNormalizedWithoutLeakingBody() {
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(
                "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"\"}}]}", MediaType.APPLICATION_JSON));
        AgentModelException empty = assertThrows(AgentModelException.class, () -> client.complete(request("x")));
        assertEquals(AgentModelErrorKind.INVALID_RESPONSE, empty.getKind());

        server.reset();
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess("{not-json " + SECRET,
                MediaType.APPLICATION_JSON));
        AgentModelException invalid = assertThrows(AgentModelException.class, () -> client.complete(request("x")));
        assertEquals(AgentModelErrorKind.INVALID_RESPONSE, invalid.getKind());
        assertFalse(invalid.getMessage().contains(SECRET));

        server.reset();
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(
                "{\"choices\":[{\"message\":{\"tool_calls\":[{\"id\":\"c1\",\"function\":"
                        + "{\"name\":\"student_search\",\"arguments\":\"[1,2]\"}}]}}]}",
                MediaType.APPLICATION_JSON));
        AgentModelException badArgs = assertThrows(AgentModelException.class, () -> client.complete(request("x")));
        assertEquals(AgentModelErrorKind.INVALID_RESPONSE, badArgs.getKind());
    }

    @Test
    void mapsHttpErrorsAndTimeoutsAndNeverEchoesSecret() {
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(MediaType.APPLICATION_JSON).body("{\"error\":\"" + SECRET + "\"}"));
        AgentModelException serverError = assertThrows(AgentModelException.class, () -> client.complete(request("x")));
        assertEquals(AgentModelErrorKind.SERVER_ERROR, serverError.getKind());
        assertEquals(500, serverError.getHttpStatus());
        assertFalse(serverError.getMessage().contains(SECRET));
        assertFalse(serverError.getMessage().contains("api.example.com"));

        server.reset();
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        AgentModelException rate = assertThrows(AgentModelException.class, () -> client.complete(request("x")));
        assertEquals(AgentModelErrorKind.RATE_LIMITED, rate.getKind());

        server.reset();
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        AgentModelException bad = assertThrows(AgentModelException.class, () -> client.complete(request("x")));
        assertEquals(AgentModelErrorKind.CLIENT_ERROR, bad.getKind());
        assertFalse(bad.isRetryable());

        ClientHttpRequestFactory timeoutFactory = (URI uri, HttpMethod method) -> {
            throw new ResourceAccessException("i/o timeout", new SocketTimeoutException("read timed out " + SECRET));
        };
        OpenAiCompatibleAgentModelClient timeoutClient = new OpenAiCompatibleAgentModelClient(
                properties, mapper, RestClient.builder().requestFactory(timeoutFactory).build());
        AgentModelException timeout = assertThrows(AgentModelException.class,
                () -> timeoutClient.complete(request("x")));
        assertEquals(AgentModelErrorKind.TIMEOUT, timeout.getKind());
        assertFalse(timeout.getMessage().contains(SECRET));
    }

    @Test
    void refusesToCallWhenEndpointIsNotWhitelisted() {
        properties.setBaseUrl("https://evil.example.com/v1");
        AgentModelException error = assertThrows(AgentModelException.class, () -> client.complete(request("x")));
        assertEquals(AgentModelErrorKind.CONFIG_ERROR, error.getKind());
        assertFalse(error.getMessage().contains("evil.example.com"));
        assertFalse(error.getMessage().contains(SECRET));
        server.verify();
    }

    private AgentModelRequest request(String userMessage) {
        AgentModelToolSpec tool = new AgentModelToolSpec("student_search", "按姓名搜索学生",
                java.util.Map.of("type", "object", "properties", java.util.Map.of()));
        return new AgentModelRequest("fake-model",
                List.of(AgentModelMessage.system("system"), AgentModelMessage.user(userMessage)),
                List.of(tool), "auto", 256, 0.2);
    }

    private static AgentProperties validProperties() {
        AgentProperties properties = new AgentProperties();
        properties.setEnabled(true);
        properties.setBaseUrl(BASE_URL);
        properties.setApiKey(SECRET);
        properties.setModel("fake-model");
        properties.setAllowedBaseUrls(List.of(BASE_URL));
        properties.setRetryBackoffMs(0);
        return properties;
    }
}
