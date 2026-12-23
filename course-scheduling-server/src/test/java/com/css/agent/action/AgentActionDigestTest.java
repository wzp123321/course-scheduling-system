package com.css.agent.action;

import com.css.agent.vo.AgentActionPreviewVO;
import com.css.agent.vo.AgentImpactVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 4.3 摘要算法：canonical JSON、revision 原文与 impact 语义集合顺序稳定性（无 Spring）。 */
class AgentActionDigestTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AgentActionRevisionService revisionService = new AgentActionRevisionService(objectMapper);
    private final AgentActionImpactService impactService = new AgentActionImpactService(objectMapper, revisionService);

    @Test
    void revisionUsesCanonicalJsonTextDirectlyAndDoesNotDependOnInputKeyOrder() throws Exception {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("z", 1);
        a.put("a", Map.of("b", "x", "a", true));
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("a", Map.of("a", true, "b", "x"));
        b.put("z", 1);
        assertEquals("{\"a\":{\"a\":true,\"b\":\"x\"},\"z\":1}", revisionService.canonicalJson(a));
        assertEquals(revisionService.canonicalJson(a), revisionService.canonicalJson(b));

        String canonical = revisionService.canonicalJson(a);
        String expected = revisionService.sha256Hex("agent-action-revision:v1\nSTUDENT_CREATE\n"
                + "teacher-tools-v1\nagent-preview-v1\n" + canonical);
        assertEquals(expected, revisionService.revision(ActionKind.STUDENT_CREATE, a, "teacher-tools-v1", "agent-preview-v1"));
        assertEquals(expected, revisionService.revision(ActionKind.STUDENT_CREATE, canonical, "teacher-tools-v1", "agent-preview-v1"));
        JsonNode node = objectMapper.readTree(canonical);
        assertEquals(expected, revisionService.revision(ActionKind.STUDENT_CREATE, node, "teacher-tools-v1", "agent-preview-v1"));
        assertTrue(expected.matches("[0-9a-f]{64}"));
        assertNotEquals(expected, revisionService.revision(ActionKind.STUDENT_CREATE, a, "teacher-tools-v2", "agent-preview-v1"));
        assertNotEquals(expected, revisionService.revision(ActionKind.STUDENT_CREATE, Map.of("a", 1), "teacher-tools-v1", "agent-preview-v1"));
    }

    @Test
    void impactDigestSortsSemanticSetsButKeepsChangesAndSummarySensitive() {
        AgentImpactVO impactA = AgentImpactVO.builder().type("LESSON").label("课次").description("A").count(1).build();
        AgentImpactVO impactB = AgentImpactVO.builder().type("BILL").label("账单").description("B").month("2026-12").build();
        AgentActionPreviewVO first = AgentActionPreviewVO.builder().title("标题").summary("摘要")
                .targetType("LESSON").targetId(1L).targetLabel("课次 1")
                .impacts(new ArrayList<>(List.of(impactA, impactB)))
                .warnings(new ArrayList<>(List.of("警告1", "警告2"))).build();
        AgentActionPreviewVO reordered = AgentActionPreviewVO.builder().title("标题").summary("摘要")
                .targetType("LESSON").targetId(1L).targetLabel("课次 1")
                .impacts(new ArrayList<>(List.of(impactB, impactA)))
                .warnings(new ArrayList<>(List.of("警告2", "警告1"))).build();
        assertEquals(impactService.digest(first), impactService.digest(reordered));
        String expected = revisionService.sha256Hex("agent-impact:v1\n"
                + revisionService.canonicalJson(impactService.snapshot(first)));
        assertEquals(expected, impactService.digest(first));
        assertTrue(expected.matches("[0-9a-f]{64}"));

        AgentActionPreviewVO changedSummary = AgentActionPreviewVO.builder().title("标题").summary("新摘要")
                .targetType("LESSON").targetId(1L).targetLabel("课次 1")
                .impacts(new ArrayList<>(List.of(impactB, impactA)))
                .warnings(new ArrayList<>(List.of("警告2", "警告1"))).build();
        assertNotEquals(expected, impactService.digest(changedSummary));
    }
}
