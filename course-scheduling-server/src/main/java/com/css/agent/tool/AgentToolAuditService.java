package com.css.agent.tool;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.agent.entity.AgentToolCall;
import com.css.agent.mapper.AgentToolCallMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 工具调用审计：每次调用在 agent_tool_call 写最小元数据；
 * 只写工具名/类型/分组/耗时/错误码/必要对象 ID/数据类别/参数 SHA-256，不写参数原文和结果正文。
 */
@Service
public class AgentToolAuditService {

    private final AgentToolCallMapper toolCallMapper;
    private final ObjectMapper objectMapper;

    public AgentToolAuditService(AgentToolCallMapper toolCallMapper, ObjectMapper objectMapper) {
        this.toolCallMapper = toolCallMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 开始一次工具调用：插入 RUNNING 行（参数只保存 SHA-256 摘要）。
     */
    public AgentToolCall begin(AgentToolContext ctx, ToolCall call, AgentTool tool) {
        AgentToolCall row = new AgentToolCall();
        row.setRunId(ctx.getRunId());
        row.setProviderCallId(call.providerCallId() == null ? "" : truncate(call.providerCallId(), 128));
        row.setToolName(tool.name());
        row.setToolType(tool.type().name());
        row.setToolGroup(tool.group().name());
        row.setStatus("RUNNING");
        row.setArgumentsDigest(argumentsDigest(call.arguments()));
        row.setCreatedAt(LocalDateTime.now());
        toolCallMapper.insert(row);
        return row;
    }

    /**
     * 结束工具调用：只更新状态/错误码/对象 ID/数据类别/耗时。
     */
    public void complete(AgentToolCall row, ToolOutcome outcome, long durationMs, LocalDateTime finishedAt) {
        if (row == null || row.getId() == null) {
            return;
        }
        boolean ok = outcome != null && outcome.ok();
        Set<String> categories = outcome == null ? Set.of() : outcome.dataCategories();
        List<Long> objectIds = outcome == null ? List.of() : outcome.objectIds();
        LambdaUpdateWrapper<AgentToolCall> update = new LambdaUpdateWrapper<AgentToolCall>()
                .eq(AgentToolCall::getId, row.getId())
                .set(AgentToolCall::getStatus, ok ? "SUCCEEDED" : "FAILED")
                .set(AgentToolCall::getErrorCode, outcome == null || outcome.error() == null
                        ? null : outcome.error().code().name())
                .set(AgentToolCall::getObjectIdsJson, objectIdsJson(objectIds))
                .set(AgentToolCall::getDataCategories, categories == null || categories.isEmpty()
                        ? null : truncate(String.join(",", categories), 255))
                .set(AgentToolCall::getDurationMs, (int) Math.min(Math.max(durationMs, 0L), Integer.MAX_VALUE))
                .set(AgentToolCall::getFinishedAt, finishedAt);
        toolCallMapper.update(null, update);
    }

    /**
     * 参数摘要：键排序后的 canonical JSON 做 SHA-256（小写 hex）。不保存原文。
     */
    public String argumentsDigest(JsonNode arguments) {
        JsonNode value = arguments == null ? JsonNodeFactory.instance.objectNode() : arguments;
        try {
            String canonical = objectMapper.writeValueAsString(canonicalize(value));
            return sha256Hex(canonical);
        } catch (Exception ex) {
            // 极端情况下退化为空对象摘要，不输出参数原文
            return sha256Hex("{}");
        }
    }

    private JsonNode canonicalize(JsonNode node) {
        if (node == null) {
            return JsonNodeFactory.instance.nullNode();
        }
        if (node.isObject()) {
            Map<String, JsonNode> sorted = new TreeMap<>();
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                sorted.put(entry.getKey(), canonicalize(entry.getValue()));
            }
            ObjectNode result = JsonNodeFactory.instance.objectNode();
            sorted.forEach(result::set);
            return result;
        }
        if (node.isArray()) {
            ArrayNode array = JsonNodeFactory.instance.arrayNode();
            for (JsonNode child : node) {
                array.add(canonicalize(child));
            }
            return array;
        }
        return node;
    }

    private String objectIdsJson(List<Long> objectIds) {
        if (objectIds == null || objectIds.isEmpty()) {
            return null;
        }
        try {
            return truncate(objectMapper.writeValueAsString(objectIds), 500);
        } catch (Exception ex) {
            return null;
        }
    }

    public static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
