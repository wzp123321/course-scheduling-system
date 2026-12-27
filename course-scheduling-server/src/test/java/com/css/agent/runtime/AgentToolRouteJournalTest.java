package com.css.agent.runtime;

import com.css.agent.context.AgentPageContext;
import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.AgentToolRouteDecision;
import com.css.agent.tool.AgentToolRouteMode;
import com.css.agent.tool.AgentToolRouteStage;
import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ClarifyCandidateBlock;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工具路由日志单测（design-detail §7.1）：条数/长度上限与白名单字段序列化。
 * 纯单测，不启动 Spring、不连库、不调模型。
 */
class AgentToolRouteJournalTest {

    private final AgentToolRouteJournal journal = new AgentToolRouteJournal();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void appendCapsCallsAndJsonLengthKeepingLatest() throws Exception {
        AgentRunContext ctx = AgentRunContext.builder().build();
        assertTrue(ctx.getRouteEntries() != null && ctx.getRouteEntries().isEmpty(),
                "默认应为空可变列表");
        for (int i = 1; i <= 20; i++) {
            journal.append(ctx, decision(i, AgentToolRouteStage.INITIAL, "R" + i));
        }
        String json = ctx.getToolRouteJson();
        JsonNode root = objectMapper.readTree(json);
        assertEquals(1, root.path("version").asInt());
        assertTrue(root.path("truncated").asBoolean(), "超过 16 条应标记 truncated");
        assertEquals(AgentToolRouteJournal.MAX_CALLS, root.path("calls").size());
        assertEquals(5, root.path("calls").get(0).path("step").asInt(), "应丢弃最早的 4 条");
        assertEquals(20, root.path("calls").get(15).path("step").asInt(), "最新一条必须保留");
        assertEquals("R20", root.path("calls").get(15).path("reason").asText());
        assertEquals(16, ctx.getRouteEntries().size());
        assertEquals(json, journal.currentJson(ctx));

        // 超过 16000 字符：持续丢弃最早条目，始终保留最新一条；极端情况截断 reason 为 TRUNCATED。
        AgentRunContext longCtx = AgentRunContext.builder().routeEntries(new ArrayList<>()).build();
        journal.append(longCtx, decision(1, AgentToolRouteStage.INITIAL, "EARLIER"));
        journal.append(longCtx, decision(2, AgentToolRouteStage.INITIAL, "EARLIER2"));
        String huge = journal.append(longCtx,
                decision(3, AgentToolRouteStage.EXPANSION_1, "X".repeat(20000)));
        assertTrue(huge.length() <= AgentToolRouteJournal.MAX_JSON_CHARS,
                "超长 JSON 必须压到上限内: " + huge.length());
        JsonNode capped = objectMapper.readTree(huge);
        assertTrue(capped.path("truncated").asBoolean());
        assertEquals(1, capped.path("calls").size(), "超长时至少保留最新一条");
        JsonNode latest = capped.path("calls").get(0);
        assertEquals(3, latest.path("step").asInt());
        assertEquals("EXPANSION_1", latest.path("stage").asText());
        assertEquals("selective", latest.path("mode").asText());
        assertEquals("TRUNCATED", latest.path("reason").asText());
        assertEquals(List.of("FINANCE"), texts(latest.path("groups")));
        assertEquals(List.of("bill_list", "finance_summary"), texts(latest.path("toolNames")));
        assertEquals(huge, longCtx.getToolRouteJson());

        // clear 清空累计与缓存。
        journal.clear(longCtx);
        assertTrue(longCtx.getRouteEntries().isEmpty());
        JsonNode cleared = objectMapper.readTree(journal.currentJson(longCtx));
        assertEquals(0, cleared.path("calls").size());
        assertFalse(cleared.path("truncated").asBoolean());
    }

    @Test
    void serializesOnlyWhitelistedRouteFields() throws Exception {
        AgentRunContext ctx = AgentRunContext.builder()
                .pendingClarify(new ClarifyCandidateBlock("student_search", "fp-secret-1",
                        List.of(new ClarifyCandidate("STUDENT", 12L, "label-secret-2", "hint-secret-3"))))
                .pageContext(AgentPageContext.empty())
                .build();
        Set<AgentToolGroup> groups = new LinkedHashSet<>(List.of(AgentToolGroup.STUDENT, AgentToolGroup.FINANCE));
        AgentToolRouteDecision decision = new AgentToolRouteDecision(1, AgentToolRouteStage.INITIAL,
                AgentToolRouteMode.SELECTIVE, groups, List.of("bill_list", "student_get"),
                "BASE+TOPIC:STUDENT+FINANCE");

        String json = journal.append(ctx, decision);
        JsonNode root = objectMapper.readTree(json);
        assertEquals(Set.of("version", "truncated", "calls"), fieldNames(root));
        assertEquals(1, root.path("version").asInt());
        assertFalse(root.path("truncated").asBoolean());
        assertEquals(1, root.path("calls").size());
        JsonNode call = root.path("calls").get(0);
        assertEquals(Set.of("step", "stage", "mode", "groups", "toolNames", "reason"), fieldNames(call));
        assertEquals(1, call.path("step").asInt());
        assertEquals("INITIAL", call.path("stage").asText());
        assertEquals("selective", call.path("mode").asText());
        assertEquals(List.of("STUDENT", "FINANCE"), texts(call.path("groups")));
        assertEquals(List.of("bill_list", "student_get"), texts(call.path("toolNames")));
        assertEquals("BASE+TOPIC:STUDENT+FINANCE", call.path("reason").asText());
        assertFalse(json.contains("label-secret-2"));
        assertFalse(json.contains("hint-secret-3"));
        assertFalse(json.contains("fp-secret-1"));
        assertEquals(json, ctx.getToolRouteJson());
    }

    private AgentToolRouteDecision decision(int step, AgentToolRouteStage stage, String reason) {
        Set<AgentToolGroup> groups = new LinkedHashSet<>(List.of(AgentToolGroup.FINANCE));
        return new AgentToolRouteDecision(step, stage, AgentToolRouteMode.SELECTIVE, groups,
                List.of("bill_list", "finance_summary"), reason);
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new LinkedHashSet<>();
        Iterator<String> iterator = node.fieldNames();
        while (iterator.hasNext()) {
            names.add(iterator.next());
        }
        return names;
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        if (array != null && array.isArray()) {
            for (JsonNode item : array) {
                values.add(item.asText());
            }
        }
        return values;
    }
}
