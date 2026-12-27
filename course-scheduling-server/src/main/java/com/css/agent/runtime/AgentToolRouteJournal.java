package com.css.agent.runtime;

import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.AgentToolRouteDecision;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 工具路由日志（design-detail §2.2 / §3.2）：只在内存中累计本次运行每次模型调用的路由记录，
 * 序列化为有上限的 JSON 供 {@code AgentRunLoop} 合并写库。
 * <p>只序列化白名单字段（step/stage/mode/groups/toolNames/reason），不包含用户消息原文、
 * 模型输出或工具参数/结果；无状态，可按 run 并发复用。</p>
 */
public class AgentToolRouteJournal {

    /** 单次运行 tool_route_json 字符上限。 */
    public static final int MAX_JSON_CHARS = 16000;
    /** 单次运行累计条目上限。 */
    public static final int MAX_CALLS = 16;

    private static final int VERSION = 1;
    private static final String REASON_TRUNCATED = "TRUNCATED";

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 单次模型调用的一条路由记录（白名单字段）。
     */
    public record RouteEntry(int step, String stage, String mode, List<String> groups,
                             List<String> toolNames, String reason) {

        public RouteEntry {
            stage = stage == null ? "" : stage;
            mode = mode == null ? "" : mode;
            groups = groups == null ? List.of() : List.copyOf(groups);
            toolNames = toolNames == null ? List.of() : List.copyOf(toolNames);
            reason = reason == null ? "" : reason;
        }
    }

    /**
     * 追加一条路由决策并返回完整 JSON（同步缓存到 {@code ctx.toolRouteJson}）。
     * <p>超过 16 条或 16000 字符时丢弃最早条目并置 {@code truncated=true}，始终保留最新一条；
     * 仅剩一条仍超限时把 reason 截断为 {@code TRUNCATED}，保持合法 JSON。</p>
     */
    public String append(AgentRunContext ctx, AgentToolRouteDecision decision) {
        if (ctx == null) {
            return null;
        }
        List<RouteEntry> entries = ensureEntries(ctx);
        boolean truncated = isTruncated(ctx.getToolRouteJson());
        if (decision != null) {
            entries.add(toEntry(decision));
        }
        while (entries.size() > MAX_CALLS) {
            entries.remove(0);
            truncated = true;
        }
        String json = serialize(entries, truncated);
        while (json.length() > MAX_JSON_CHARS && entries.size() > 1) {
            entries.remove(0);
            truncated = true;
            json = serialize(entries, truncated);
        }
        if (json.length() > MAX_JSON_CHARS) {
            // 极端情况（如单条 reason 超长）：截断 reason 兜底，保持结构与合法 JSON。
            for (int i = 0; i < entries.size(); i++) {
                RouteEntry entry = entries.get(i);
                entries.set(i, new RouteEntry(entry.step(), entry.stage(), entry.mode(), entry.groups(),
                        entry.toolNames(), REASON_TRUNCATED));
            }
            truncated = true;
            json = serialize(entries, truncated);
        }
        ctx.setToolRouteJson(json);
        return json;
    }

    /** 当前累计记录的 JSON（保持最近一次截断标记）。 */
    public String currentJson(AgentRunContext ctx) {
        if (ctx == null) {
            return null;
        }
        List<RouteEntry> entries = ctx.getRouteEntries();
        boolean truncated = isTruncated(ctx.getToolRouteJson());
        String json = serialize(entries == null ? List.of() : entries, truncated);
        ctx.setToolRouteJson(json);
        return json;
    }

    /** 清空当前运行的累计记录与缓存。 */
    public void clear(AgentRunContext ctx) {
        if (ctx == null) {
            return;
        }
        if (ctx.getRouteEntries() != null) {
            ctx.getRouteEntries().clear();
        }
        ctx.setToolRouteJson(null);
    }

    private List<RouteEntry> ensureEntries(AgentRunContext ctx) {
        List<RouteEntry> entries = ctx.getRouteEntries();
        if (entries == null) {
            entries = new ArrayList<>();
            ctx.setRouteEntries(entries);
        }
        return entries;
    }

    private RouteEntry toEntry(AgentToolRouteDecision decision) {
        List<String> groups = new ArrayList<>();
        if (decision.groups() != null) {
            for (AgentToolGroup group : decision.groups()) {
                if (group != null) {
                    groups.add(group.name());
                }
            }
        }
        String stage = decision.stage() == null ? "" : decision.stage().name();
        String mode = decision.mode() == null ? "" : decision.mode().name().toLowerCase(Locale.ROOT);
        String reason = decision.reason() == null ? "" : decision.reason();
        return new RouteEntry(decision.step(), stage, mode, groups,
                decision.toolNames() == null ? List.of() : decision.toolNames(), reason);
    }

    private String serialize(List<RouteEntry> entries, boolean truncated) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("version", VERSION);
        root.put("truncated", truncated);
        ArrayNode calls = root.putArray("calls");
        for (RouteEntry entry : entries) {
            ObjectNode node = calls.addObject();
            node.put("step", entry.step());
            node.put("stage", entry.stage());
            node.put("mode", entry.mode());
            ArrayNode groups = node.putArray("groups");
            for (String group : entry.groups()) {
                groups.add(group);
            }
            ArrayNode toolNames = node.putArray("toolNames");
            for (String toolName : entry.toolNames()) {
                toolNames.add(toolName);
            }
            node.put("reason", entry.reason());
        }
        return root.toString();
    }

    private static boolean isTruncated(String cachedJson) {
        return cachedJson != null && cachedJson.contains("\"truncated\":true");
    }
}
