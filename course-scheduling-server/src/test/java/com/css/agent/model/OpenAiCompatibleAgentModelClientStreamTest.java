package com.css.agent.model;

import com.css.agent.config.AgentProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 流式适配器：SSE 帧解析、增量聚合、工具参数分片拼接、非法响应、超时与取消中断。
 */
class OpenAiCompatibleAgentModelClientStreamTest {

    private static final String SECRET = "sk-stream-test-secret-0001";

    private HttpServer server;
    private AgentProperties properties;
    private OpenAiCompatibleAgentModelClient client;
    private final ObjectMapper mapper = new ObjectMapper();
    private volatile String lastRequestBody;
    private volatile String lastAuthorization;
    private volatile String sseResponse = "";
    private volatile int responseStatus = 200;
    private volatile boolean stall;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", this::handleRequest);
        server.start();
        properties = new AgentProperties();
        properties.setEnabled(true);
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        properties.setApiKey(SECRET);
        properties.setModel("fake-model");
        properties.setAllowedBaseUrls(List.of(properties.getBaseUrl()));
        properties.setStreamFlushChars(3);
        properties.setStreamFlushIntervalMs(500);
        properties.setConnectTimeoutMs(1000);
        properties.setModelTimeoutMs(2000);
        client = new OpenAiCompatibleAgentModelClient(properties, mapper);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void streamsAggregatedTextDeltasAndUsage() {
        stubSse("""
                data: {"choices":[{"index":0,"delta":{"content":"你"}}]}

                data: {"choices":[{"index":0,"delta":{"content":"好"}}]}

                data: {"choices":[{"index":0,"delta":{"content":"，"}}]}

                data: {"choices":[{"index":0,"delta":{"content":"世"}}]}

                data: {"choices":[{"index":0,"delta":{"content":"界"}}]}

                data: {"choices":[{"index":0,"delta":{"content":"！"},"finish_reason":"stop"}]}

                data: {"choices":[],"usage":{"prompt_tokens":10,"completion_tokens":6,"total_tokens":16}}

                data: [DONE]

                """);

        List<String> deltas = new ArrayList<>();
        AgentModelResponse response = client.complete(request(null), deltas::add);

        assertEquals("你好，世界！", response.content());
        assertEquals("stop", response.finishReason());
        assertNotNull(response.usage());
        assertEquals(10, response.usage().promptTokens());
        assertEquals(6, response.usage().completionTokens());
        assertTrue(deltas.size() >= 2, "按 3 字符阈值应产生多条增量");
        assertEquals("你好，世界！", String.join("", deltas));
        assertFalse(response.hasToolCalls());
        assertTrue(lastRequestBody.contains("\"stream\":true"));
        assertTrue(lastRequestBody.contains("\"include_usage\":true"));
        assertEquals("Bearer " + SECRET, lastAuthorization);
    }

    @Test
    void assemblesStreamedToolCallFragmentsWithSameValidation() throws Exception {
        stubSse("""
                data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"student_","arguments":"{\\"name\\":"}}]}}]}

                data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"name":"search","arguments":"\\"张\\"}"}}]}}]}

                data: {"choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}]}

                data: [DONE]

                """);

        List<String> deltas = new ArrayList<>();
        AgentModelResponse response = client.complete(request(null), deltas::add);

        assertTrue(deltas.isEmpty(), "工具调用分片不得作为对话文本推送");
        assertEquals(1, response.toolCalls().size());
        assertEquals("call_1", response.toolCalls().get(0).id());
        assertEquals("student_search", response.toolCalls().get(0).name());
        assertEquals("{\"name\":\"张\"}", response.toolCalls().get(0).argumentsJson());
        assertEquals("tool_calls", response.finishReason());
        assertNull(response.usage());
    }

    @Test
    void rejectsInvalidToolArgumentsAndExcessiveToolCalls() {
        stubSse("""
                data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"c1","type":"function","function":{"name":"student_search","arguments":"[1,2]"}}]}}]}

                data: [DONE]

                """);
        AgentModelException badArgs = assertThrows(AgentModelException.class,
                () -> client.complete(request(null), ignored -> { }));
        assertEquals(AgentModelErrorKind.INVALID_RESPONSE, badArgs.getKind());

        properties.setMaxToolCallsPerModelResponse(1);
        stubSse("""
                data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"c1","type":"function","function":{"name":"a","arguments":"{}"}}]}}]}

                data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":1,"id":"c2","type":"function","function":{"name":"b","arguments":"{}"}}]}}]}

                data: [DONE]

                """);
        AgentModelException tooMany = assertThrows(AgentModelException.class,
                () -> client.complete(request(null), ignored -> { }));
        assertEquals(AgentModelErrorKind.INVALID_RESPONSE, tooMany.getKind());
    }

    @Test
    void rejectsEmptyAndMalformedStream() {
        stubSse("data: [DONE]\n\n");
        AgentModelException empty = assertThrows(AgentModelException.class,
                () -> client.complete(request(null), ignored -> { }));
        assertEquals(AgentModelErrorKind.INVALID_RESPONSE, empty.getKind());

        stubSse("data: {broken " + SECRET + "\n\n");
        AgentModelException malformed = assertThrows(AgentModelException.class,
                () -> client.complete(request(null), ignored -> { }));
        assertEquals(AgentModelErrorKind.INVALID_RESPONSE, malformed.getKind());
        assertFalse(malformed.getMessage().contains(SECRET));
    }

    @Test
    void mapsNon200StatusWithoutLeakingBody() {
        responseStatus = 429;
        sseResponse = "{\"error\":\"" + SECRET + "\"}";
        AgentModelException error = assertThrows(AgentModelException.class,
                () -> client.complete(request(null), ignored -> { }));
        assertEquals(AgentModelErrorKind.RATE_LIMITED, error.getKind());
        assertFalse(error.getMessage().contains(SECRET));
    }

    @Test
    void timesOutWhenUpstreamStopsSendingData() {
        properties.setModelTimeoutMs(400);
        stall = true;
        AgentModelException error = assertThrows(AgentModelException.class,
                () -> client.complete(request(null), ignored -> { }));
        assertEquals(AgentModelErrorKind.TIMEOUT, error.getKind());
    }

    @Test
    void abortsUpstreamWhenDeltaConsumerThrows() {
        stubSse("""
                data: {"choices":[{"index":0,"delta":{"content":"第一段文本"}}]}

                data: {"choices":[{"index":0,"delta":{"content":"第二段不应到达"}}]}

                data: [DONE]

                """);
        assertThrows(AgentStreamAbortException.class, () -> client.complete(request(null), chunk -> {
            throw new AgentStreamAbortException();
        }));
    }

    private void handleRequest(HttpExchange exchange) throws IOException {
        captureRequest(exchange);
        if (stall) {
            exchange.sendResponseHeaders(200, 0);
            try {
                Thread.sleep(3000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            return;
        }
        byte[] body = sseResponse.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type",
                responseStatus == 200 ? "text/event-stream" : "application/json");
        exchange.sendResponseHeaders(responseStatus, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private void stubSse(String sseBody) {
        responseStatus = 200;
        stall = false;
        sseResponse = sseBody;
    }

    private void captureRequest(HttpExchange exchange) throws IOException {
        lastRequestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        lastAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
    }

    private AgentModelRequest request(Instant deadline) {
        return new AgentModelRequest("fake-model", List.of(AgentModelMessage.user("你好")),
                List.of(), null, 128, 0.2, deadline);
    }
}
