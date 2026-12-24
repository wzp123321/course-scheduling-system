package com.css.agent.model;

import com.css.agent.config.AgentProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.http.client.JdkClientHttpRequestFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * OpenAI 兼容 {@code POST {baseUrl}/chat/completions} 适配器。
 * <ul>
 *   <li>{@link #complete(AgentModelRequest)} 保留非流式路径（摘要与测试替身兼容）；</li>
 *   <li>{@link #complete(AgentModelRequest, Consumer)} 走 SSE 流式读取并按阈值聚合推送增量文本；</li>
 *   <li>只解析 choices[0].delta / message 与 usage；tool_calls[].function.arguments 必须是 JSON 对象字符串；</li>
 *   <li>不跟随重定向、不访问模型响应中给出的任何 URL；</li>
 *   <li>每次调用前重新校验 {@link AgentProperties#modelConfigIssue()}，且异常不包含密钥/响应正文。</li>
 * </ul>
 */
public class OpenAiCompatibleAgentModelClient implements AgentModelClient {

    private static final int MAX_TOOL_ARGUMENTS_CHARS = 65536;
    private static final long WATCHDOG_INTERVAL_MS = 200L;

    private final AgentProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    private final HttpClient httpClient;

    public OpenAiCompatibleAgentModelClient(AgentProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, newRestClient(properties));
    }

    /** 测试可传入绑定到 MockRestServiceServer 的 RestClient。 */
    public OpenAiCompatibleAgentModelClient(AgentProperties properties, ObjectMapper objectMapper,
                                            RestClient restClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.restClient = restClient;
        this.httpClient = newHttpClient(properties);
    }

    /** 不跟随重定向的 JDK HttpClient 请求工厂（非流式路径）。 */
    public static RestClient newRestClient(AgentProperties properties) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(newHttpClient(properties));
        requestFactory.setReadTimeout(Duration.ofMillis(Math.max(1, properties.getModelTimeoutMs())));
        return RestClient.builder().requestFactory(requestFactory).build();
    }

    private static HttpClient newHttpClient(AgentProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(1, properties.getConnectTimeoutMs())))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public AgentModelResponse complete(AgentModelRequest request) {
        validateRequest(request);
        String endpoint = properties.normalizedBaseUrl() + "/chat/completions";
        String payload;
        try {
            payload = objectMapper.writeValueAsString(buildBody(request, false));
        } catch (JsonProcessingException e) {
            throw new AgentModelException(AgentModelErrorKind.CLIENT_ERROR, 400);
        }

        String raw;
        try {
            raw = restClient.post()
                    .uri(URI.create(endpoint))
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .body(payload)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            throw mapStatus(e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            if (isTimeout(e)) {
                throw new AgentModelException(AgentModelErrorKind.TIMEOUT, null);
            }
            throw new AgentModelException(AgentModelErrorKind.NETWORK_ERROR, null);
        } catch (RuntimeException e) {
            throw new AgentModelException(AgentModelErrorKind.NETWORK_ERROR, null);
        }
        return parse(raw);
    }

    @Override
    public AgentModelResponse complete(AgentModelRequest request, Consumer<String> onDelta) {
        if (onDelta == null) {
            return complete(request);
        }
        validateRequest(request);
        String endpoint = properties.normalizedBaseUrl() + "/chat/completions";
        String payload;
        try {
            payload = objectMapper.writeValueAsString(buildBody(request, true));
        } catch (JsonProcessingException e) {
            throw new AgentModelException(AgentModelErrorKind.CLIENT_ERROR, 400);
        }
        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(endpoint))
                .header("Authorization", "Bearer " + properties.getApiKey())
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
        CompletableFuture<HttpResponse<InputStream>> future = httpClient.sendAsync(
                httpRequest, HttpResponse.BodyHandlers.ofInputStream());
        HttpResponse<InputStream> httpResponse;
        try {
            httpResponse = future.get(Math.max(1, properties.getModelTimeoutMs()), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new AgentModelException(AgentModelErrorKind.TIMEOUT);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw new AgentModelException(AgentModelErrorKind.NETWORK_ERROR);
        } catch (ExecutionException e) {
            future.cancel(true);
            throw mapExecutionCause(e.getCause());
        }
        int status = httpResponse.statusCode();
        if (status != 200) {
            closeQuietly(httpResponse.body());
            throw mapStatus(status);
        }
        return readStream(httpResponse.body(), request, onDelta);
    }

    private void validateRequest(AgentModelRequest request) {
        if (properties.modelConfigIssue() != null) {
            throw new AgentModelException(AgentModelErrorKind.CONFIG_ERROR);
        }
        if (request == null || request.messages() == null || request.messages().isEmpty()) {
            throw new AgentModelException(AgentModelErrorKind.CLIENT_ERROR, 400);
        }
    }

    private ObjectNode buildBody(AgentModelRequest request, boolean stream) {
        ObjectNode body = objectMapper.createObjectNode();
        String model = request.model() == null || request.model().isBlank()
                ? properties.getModel() : request.model();
        body.put("model", model);
        body.put("stream", stream);
        if (stream) {
            body.putObject("stream_options").put("include_usage", true);
        }

        ArrayNode messages = body.putArray("messages");
        for (AgentModelMessage message : request.messages()) {
            if (message == null || message.role() == null || message.role().isBlank()) {
                continue;
            }
            ObjectNode item = messages.addObject();
            item.put("role", message.role());
            if (message.content() != null) {
                item.put("content", message.content());
            } else if ("assistant".equals(message.role())) {
                item.putNull("content");
            } else {
                item.put("content", "");
            }
            if (message.toolCallId() != null) {
                item.put("tool_call_id", message.toolCallId());
            }
            if (message.name() != null) {
                item.put("name", message.name());
            }
            if (message.toolCalls() != null && !message.toolCalls().isEmpty()) {
                ArrayNode calls = item.putArray("tool_calls");
                for (AgentModelToolCall call : message.toolCalls()) {
                    ObjectNode c = calls.addObject();
                    c.put("id", call.id());
                    c.put("type", "function");
                    ObjectNode function = c.putObject("function");
                    function.put("name", call.name());
                    function.put("arguments", call.argumentsJson() == null ? "{}" : call.argumentsJson());
                }
            }
        }

        if (request.tools() != null && !request.tools().isEmpty()) {
            ArrayNode tools = body.putArray("tools");
            for (AgentModelToolSpec tool : request.tools()) {
                ObjectNode t = tools.addObject();
                t.put("type", "function");
                ObjectNode function = t.putObject("function");
                function.put("name", tool.name());
                function.put("description", tool.description() == null ? "" : tool.description());
                if (tool.parameters() == null) {
                    function.putObject("parameters").put("type", "object").put("properties", objectMapper.createObjectNode());
                } else {
                    function.set("parameters", objectMapper.valueToTree(tool.parameters()));
                }
            }
        }
        if (request.toolChoice() != null && !request.toolChoice().isBlank()) {
            body.put("tool_choice", request.toolChoice());
        }
        body.put("max_tokens", request.maxOutputTokens() == null
                ? properties.getMaxOutputTokens() : Math.max(1, request.maxOutputTokens()));
        double temperature = request.temperature() == null
                ? properties.getTemperature() : request.temperature();
        body.put("temperature", temperature);
        return body;
    }

    private AgentModelResponse parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(raw);
        } catch (JsonProcessingException e) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }
        if (root == null || !root.isObject()) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }
        JsonNode choices = root.get("choices");
        if (choices == null || !choices.isArray() || choices.isEmpty()) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }
        JsonNode first = choices.get(0);
        JsonNode message = first == null ? null : first.get("message");
        if (message == null || !message.isObject()) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }

        String content = null;
        JsonNode contentNode = message.get("content");
        if (contentNode != null && !contentNode.isNull()) {
            if (!contentNode.isTextual()) {
                throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
            }
            content = contentNode.asText();
        }

        List<AgentModelToolCall> toolCalls = validateToolCalls(message.get("tool_calls"));
        boolean hasText = content != null && !content.isBlank();
        if (!hasText && toolCalls.isEmpty()) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }

        String finishReason = text(first.get("finish_reason"));
        AgentModelUsage usage = parseUsage(root.get("usage"));
        return new AgentModelResponse(content, toolCalls, finishReason, usage);
    }

    /** 流式与非流式共用的严格 tool_calls 校验与 JSON 规范化。 */
    private List<AgentModelToolCall> validateToolCalls(JsonNode calls) {
        List<AgentModelToolCall> toolCalls = new ArrayList<>();
        if (calls == null || calls.isNull()) {
            return toolCalls;
        }
        if (!calls.isArray()) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }
        if (calls.size() > properties.getMaxToolCallsPerModelResponse()) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }
        Set<String> ids = new HashSet<>();
        for (JsonNode call : calls) {
            if (call == null || !call.isObject()) {
                throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
            }
            String id = text(call.get("id"));
            JsonNode function = call.get("function");
            String name = function == null ? null : text(function.get("name"));
            String arguments = function == null ? null : text(function.get("arguments"));
            if (id == null || id.isBlank() || name == null || name.isBlank()
                    || arguments == null || arguments.isBlank() || !ids.add(id)) {
                throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
            }
            JsonNode parsedArguments;
            try {
                parsedArguments = objectMapper.readTree(arguments);
            } catch (JsonProcessingException e) {
                throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
            }
            if (parsedArguments == null || !parsedArguments.isObject()) {
                throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
            }
            toolCalls.add(new AgentModelToolCall(id, name, parsedArguments.toString()));
        }
        return toolCalls;
    }

    private AgentModelResponse readStream(InputStream body, AgentModelRequest request, Consumer<String> onDelta) {
        AtomicLong lastReadNanos = new AtomicLong(System.nanoTime());
        AtomicReference<InputStream> bodyRef = new AtomicReference<>(body);
        long idleTimeoutNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(1, properties.getModelTimeoutMs()));
        ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "agent-model-stream-watchdog");
            t.setDaemon(true);
            return t;
        });
        ScheduledFuture<?> watchTask = watchdog.scheduleAtFixedRate(() -> {
            if (System.nanoTime() - lastReadNanos.get() > idleTimeoutNanos) {
                closeQuietly(bodyRef.get());
            }
        }, WATCHDOG_INTERVAL_MS, WATCHDOG_INTERVAL_MS, TimeUnit.MILLISECONDS);
        try {
            return parseSse(body, request, onDelta, lastReadNanos);
        } catch (AgentStreamAbortException e) {
            throw e;
        } catch (AgentModelException e) {
            throw e;
        } catch (IOException e) {
            if (deadlineExceeded(request) || System.nanoTime() - lastReadNanos.get() >= idleTimeoutNanos) {
                throw new AgentModelException(AgentModelErrorKind.TIMEOUT);
            }
            throw new AgentModelException(AgentModelErrorKind.NETWORK_ERROR);
        } catch (RuntimeException e) {
            throw new AgentModelException(AgentModelErrorKind.NETWORK_ERROR);
        } finally {
            watchTask.cancel(true);
            watchdog.shutdownNow();
            closeQuietly(body);
        }
    }

    private AgentModelResponse parseSse(InputStream body, AgentModelRequest request,
                                        Consumer<String> onDelta, AtomicLong lastReadNanos) throws IOException {
        StringBuilder content = new StringBuilder();
        StringBuilder pending = new StringBuilder();
        long lastFlushNanos = System.nanoTime();
        int flushChars = Math.max(1, properties.getStreamFlushChars());
        long flushIntervalNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(1, properties.getStreamFlushIntervalMs()));
        Map<Integer, ToolCallAccumulator> accumulators = new TreeMap<>();
        String finishReason = null;
        AgentModelUsage usage = null;

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lastReadNanos.set(System.nanoTime());
                if (deadlineExceeded(request)) {
                    throw new AgentModelException(AgentModelErrorKind.TIMEOUT);
                }
                if (!line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring(5).trim();
                if (data.isEmpty()) {
                    continue;
                }
                if ("[DONE]".equals(data)) {
                    break;
                }
                JsonNode frame;
                try {
                    frame = objectMapper.readTree(data);
                } catch (JsonProcessingException e) {
                    throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
                }
                if (frame == null || !frame.isObject()) {
                    throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
                }
                JsonNode usageNode = frame.get("usage");
                if (usageNode != null && !usageNode.isNull()) {
                    usage = parseUsage(usageNode);
                }
                JsonNode choices = frame.get("choices");
                if (choices == null || !choices.isArray() || choices.isEmpty()) {
                    continue;
                }
                JsonNode first = choices.get(0);
                if (first == null || !first.isObject()) {
                    throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
                }
                String reason = text(first.get("finish_reason"));
                if (reason != null) {
                    finishReason = reason;
                }
                JsonNode delta = first.get("delta");
                if (delta == null || !delta.isObject()) {
                    continue;
                }
                JsonNode contentNode = delta.get("content");
                if (contentNode != null && !contentNode.isNull()) {
                    if (!contentNode.isTextual()) {
                        throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
                    }
                    String piece = contentNode.asText();
                    if (!piece.isEmpty()) {
                        content.append(piece);
                        pending.append(piece);
                        long now = System.nanoTime();
                        if (pending.length() >= flushChars || now - lastFlushNanos >= flushIntervalNanos) {
                            flush(pending, onDelta);
                            lastFlushNanos = now;
                        }
                    }
                }
                JsonNode calls = delta.get("tool_calls");
                if (calls != null && !calls.isNull()) {
                    flush(pending, onDelta);
                    lastFlushNanos = System.nanoTime();
                    if (!calls.isArray()) {
                        throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
                    }
                    int maxCalls = Math.max(1, properties.getMaxToolCallsPerModelResponse());
                    for (JsonNode piece : calls) {
                        if (piece == null || !piece.isObject()) {
                            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
                        }
                        JsonNode indexNode = piece.get("index");
                        if (indexNode == null || !indexNode.isIntegralNumber()
                                || indexNode.asInt() < 0 || indexNode.asInt() >= maxCalls) {
                            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
                        }
                        ToolCallAccumulator acc = accumulators.computeIfAbsent(indexNode.asInt(),
                                ignored -> new ToolCallAccumulator());
                        JsonNode idNode = piece.get("id");
                        if (idNode != null && !idNode.isNull()) {
                            String id = text(idNode);
                            if (id == null || id.isBlank() || (acc.id != null && !acc.id.equals(id))) {
                                throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
                            }
                            acc.id = id;
                        }
                        JsonNode function = piece.get("function");
                        if (function != null && !function.isNull()) {
                            if (!function.isObject()) {
                                throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
                            }
                            JsonNode nameNode = function.get("name");
                            if (nameNode != null && !nameNode.isNull()) {
                                String name = text(nameNode);
                                if (name == null) {
                                    throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
                                }
                                acc.name = acc.name == null ? name : acc.name + name;
                            }
                            JsonNode argsNode = function.get("arguments");
                            if (argsNode != null && !argsNode.isNull()) {
                                String args = text(argsNode);
                                if (args == null) {
                                    throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
                                }
                                acc.arguments.append(args);
                                if (acc.arguments.length() > MAX_TOOL_ARGUMENTS_CHARS) {
                                    throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
                                }
                            }
                        }
                    }
                }
            }
        }
        flush(pending, onDelta);

        ArrayNode assembledCalls = objectMapper.createArrayNode();
        for (ToolCallAccumulator acc : accumulators.values()) {
            ObjectNode call = assembledCalls.addObject();
            call.put("id", acc.id);
            ObjectNode function = call.putObject("function");
            function.put("name", acc.name);
            function.put("arguments", acc.arguments.toString());
        }
        List<AgentModelToolCall> toolCalls = validateToolCalls(assembledCalls);
        String finalContent = content.length() == 0 ? null : content.toString();
        boolean hasText = finalContent != null && !finalContent.isBlank();
        if (!hasText && toolCalls.isEmpty()) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }
        return new AgentModelResponse(finalContent, toolCalls, finishReason, usage);
    }

    private static void flush(StringBuilder pending, Consumer<String> onDelta) {
        if (pending.length() == 0) {
            return;
        }
        String chunk = pending.toString();
        pending.setLength(0);
        onDelta.accept(chunk);
    }

    private static boolean deadlineExceeded(AgentModelRequest request) {
        return request.deadline() != null && !Instant.now().isBefore(request.deadline());
    }

    private static void closeQuietly(InputStream stream) {
        if (stream != null) {
            try {
                stream.close();
            } catch (IOException ignored) {
                // 关闭上游流时不传播次要异常
            }
        }
    }

    private AgentModelException mapExecutionCause(Throwable cause) {
        if (cause instanceof AgentStreamAbortException) {
            throw (AgentStreamAbortException) cause;
        }
        if (isTimeout(cause)) {
            return new AgentModelException(AgentModelErrorKind.TIMEOUT);
        }
        return new AgentModelException(AgentModelErrorKind.NETWORK_ERROR);
    }

    private static AgentModelException mapStatus(int status) {
        if (status == 429) {
            return new AgentModelException(AgentModelErrorKind.RATE_LIMITED, status);
        }
        if (status >= 500) {
            return new AgentModelException(AgentModelErrorKind.SERVER_ERROR, status);
        }
        return new AgentModelException(AgentModelErrorKind.CLIENT_ERROR, status);
    }

    private AgentModelUsage parseUsage(JsonNode usage) {
        if (usage == null || usage.isNull()) {
            return null;
        }
        if (!usage.isObject()) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }
        Integer prompt = intOrNull(usage.get("prompt_tokens"));
        Integer completion = intOrNull(usage.get("completion_tokens"));
        Integer total = intOrNull(usage.get("total_tokens"));
        if (prompt == null && completion == null && total == null) {
            return null;
        }
        return new AgentModelUsage(prompt, completion, total).normalized();
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }
        return node.asText();
    }

    private static Integer intOrNull(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isIntegralNumber()) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }
        long value = node.asLong();
        if (value < 0 || value > Integer.MAX_VALUE) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }
        return (int) value;
    }

    private static boolean isTimeout(Throwable error) {
        Throwable cursor = error;
        int depth = 0;
        while (cursor != null && depth++ < 8) {
            if (cursor instanceof HttpTimeoutException || cursor instanceof SocketTimeoutException
                    || cursor instanceof java.util.concurrent.TimeoutException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static final class ToolCallAccumulator {
        private String id;
        private String name;
        private final StringBuilder arguments = new StringBuilder();
    }
}
