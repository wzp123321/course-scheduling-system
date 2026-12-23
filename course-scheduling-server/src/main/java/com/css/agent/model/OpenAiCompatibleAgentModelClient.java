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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * OpenAI 兼容 {@code POST {baseUrl}/chat/completions} 非流式适配器。
 * <ul>
 *   <li>只接受 HTTP 200 + JSON；只解析 choices[0].message / usage；</li>
 *   <li>tool_calls[].function.arguments 必须是 JSON 对象字符串；</li>
 *   <li>不跟随重定向、不访问模型响应中给出的任何 URL；</li>
 *   <li>每次调用前重新校验 {@link AgentProperties#modelConfigIssue()}，且异常不包含密钥/响应正文。</li>
 * </ul>
 */
public class OpenAiCompatibleAgentModelClient implements AgentModelClient {

    private final AgentProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public OpenAiCompatibleAgentModelClient(AgentProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, newRestClient(properties));
    }

    /** 测试可传入绑定到 MockRestServiceServer 的 RestClient。 */
    public OpenAiCompatibleAgentModelClient(AgentProperties properties, ObjectMapper objectMapper,
                                            RestClient restClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.restClient = restClient;
    }

    /** 不跟随重定向的 JDK HttpClient 请求工厂。 */
    public static RestClient newRestClient(AgentProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(1, properties.getConnectTimeoutMs())))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(Math.max(1, properties.getModelTimeoutMs())));
        return RestClient.builder().requestFactory(requestFactory).build();
    }

    @Override
    public AgentModelResponse complete(AgentModelRequest request) {
        if (properties.modelConfigIssue() != null) {
            throw new AgentModelException(AgentModelErrorKind.CONFIG_ERROR);
        }
        if (request == null || request.messages() == null || request.messages().isEmpty()) {
            throw new AgentModelException(AgentModelErrorKind.CLIENT_ERROR, 400);
        }
        String endpoint = properties.normalizedBaseUrl() + "/chat/completions";
        String payload;
        try {
            payload = objectMapper.writeValueAsString(buildBody(request));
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
            int status = e.getStatusCode().value();
            if (status == 429) {
                throw new AgentModelException(AgentModelErrorKind.RATE_LIMITED, status);
            }
            if (status >= 500) {
                throw new AgentModelException(AgentModelErrorKind.SERVER_ERROR, status);
            }
            throw new AgentModelException(AgentModelErrorKind.CLIENT_ERROR, status);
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

    private ObjectNode buildBody(AgentModelRequest request) {
        ObjectNode body = objectMapper.createObjectNode();
        String model = request.model() == null || request.model().isBlank()
                ? properties.getModel() : request.model();
        body.put("model", model);
        body.put("stream", false);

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

        List<AgentModelToolCall> toolCalls = new java.util.ArrayList<>();
        JsonNode calls = message.get("tool_calls");
        if (calls != null && !calls.isNull()) {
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
        }
        boolean hasText = content != null && !content.isBlank();
        if (!hasText && toolCalls.isEmpty()) {
            throw new AgentModelException(AgentModelErrorKind.INVALID_RESPONSE);
        }

        String finishReason = text(first.get("finish_reason"));
        AgentModelUsage usage = parseUsage(root.get("usage"));
        return new AgentModelResponse(content, toolCalls, finishReason, usage);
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
}
