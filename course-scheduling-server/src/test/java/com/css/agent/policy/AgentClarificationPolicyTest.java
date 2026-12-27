package com.css.agent.policy;

import com.css.agent.tool.AgentTool;
import com.css.agent.tool.AgentToolContext;
import com.css.agent.tool.AgentToolGroup;
import com.css.agent.tool.ClarifyCandidate;
import com.css.agent.tool.ToolCallException;
import com.css.agent.tool.ToolErrorCode;
import com.css.agent.tool.ToolType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 澄清候选策略行为锁定（design-detail §5.4 / §7.1 / D16）：
 * 候选为空（含失效后 Loader 返回空候选）时不约束 PREPARE/GUIDE 引用；
 * 候选存在且引用 ID 不在候选集合内时仍抛出既有 CANDIDATE_NOT_ALLOWED。
 * <p>纯单测，不启动 Spring、不连库；AgentClarificationPolicy 按设计要求不改代码，仅以测试锁定既有行为。</p>
 */
class AgentClarificationPolicyTest {

    private final AgentClarificationPolicy policy = new AgentClarificationPolicy();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void noActiveCandidatesAllowsPrepareReferenceForAnyOwnedStudent() throws Exception {
        AgentTool prepare = tool("prepare_student_update", ToolType.PREPARE);
        AgentTool guide = tool("guide_student_pause", ToolType.GUIDE);
        JsonNode prepareArgs = objectMapper.readTree("{\"studentId\":9001,\"remark\":\"更新备注\"}");
        JsonNode guideArgs = objectMapper.readTree("{\"studentId\":9002}");
        JsonNode nestedArgs = objectMapper.readTree("{\"changes\":[{\"studentId\":9003},{\"originLessonId\":7001}]}");

        List<List<ClarifyCandidate>> variants = new ArrayList<>();
        variants.add(null);
        variants.add(List.of());
        for (List<ClarifyCandidate> candidates : variants) {
            AgentToolContext ctx = context(candidates);
            assertTrue(policy.activeCandidates(ctx).isEmpty(), "空候选（null 或空列表）应返回空表");
            assertTrue(policy.candidateIdsByType(ctx).isEmpty(), "空候选不得产生类型约束");
            // 候选为空时不拦截任意归属学生的 PREPARE/GUIDE 引用（归属与业务规则由工具自身重新校验）
            assertDoesNotThrow(() -> policy.assertReferenceAllowed(ctx, prepare, prepareArgs));
            assertDoesNotThrow(() -> policy.assertReferenceAllowed(ctx, guide, guideArgs));
            assertDoesNotThrow(() -> policy.assertReferenceAllowed(ctx, prepare, nestedArgs));
        }
    }

    @Test
    void activeCandidateMismatchStillRejected() throws Exception {
        AgentTool prepare = tool("prepare_student_update", ToolType.PREPARE);
        AgentToolContext ctx = context(List.of(
                new ClarifyCandidate("STUDENT", 12L, "王小明（三年级，状态：在读）", "2024-09 入学")));

        JsonNode mismatched = objectMapper.readTree("{\"studentId\":9001,\"remark\":\"更新备注\"}");
        ToolCallException ex = assertThrows(ToolCallException.class,
                () -> policy.assertReferenceAllowed(ctx, prepare, mismatched),
                "候选存在且引用不在候选集合内时必须继续拒绝");
        assertEquals(ToolErrorCode.CANDIDATE_NOT_ALLOWED, ex.code());
        assertTrue(ex.getMessage() != null && ex.getMessage().contains("$.studentId"), ex.getMessage());

        // 命中候选集合的引用仍允许通过，证明拒绝来自候选集合约束而非其他原因
        JsonNode allowed = objectMapper.readTree("{\"studentId\":12,\"remark\":\"更新备注\"}");
        assertDoesNotThrow(() -> policy.assertReferenceAllowed(ctx, prepare, allowed));

        // 嵌套数组引用同样按候选集合校验
        JsonNode nestedMismatch = objectMapper.readTree("{\"changes\":[{\"studentId\":9001}]}");
        ToolCallException nestedEx = assertThrows(ToolCallException.class,
                () -> policy.assertReferenceAllowed(ctx, prepare, nestedMismatch));
        assertEquals(ToolErrorCode.CANDIDATE_NOT_ALLOWED, nestedEx.code());
        assertTrue(nestedEx.getMessage() != null && nestedEx.getMessage().contains("$.changes[0].studentId"),
                nestedEx.getMessage());
    }

    private AgentToolContext context(List<ClarifyCandidate> candidates) {
        return AgentToolContext.builder()
                .runId(1L)
                .conversationId(2L)
                .teacherId(3L)
                .area(AgentArea.ADMIN)
                .activeCandidates(candidates)
                .build();
    }

    private AgentTool tool(String name, ToolType type) {
        return new AgentTool(name, "标题-" + name, "说明", AgentToolGroup.STUDENT, type,
                Set.of(AgentArea.ADMIN), JsonNodeFactory.instance.objectNode(), (ctx, args) -> null);
    }
}
