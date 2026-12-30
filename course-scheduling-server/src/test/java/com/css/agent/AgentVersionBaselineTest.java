package com.css.agent;

import com.css.agent.config.AgentPromptTemplate;
import com.css.agent.config.AgentProperties;
import com.css.agent.tool.AgentToolRegistry;
import com.css.support.AbstractApiTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 离线版本一致性检查（准确率回归门禁）：当前派生的 prompt_version 与 tool_schema_version
 * 必须与 scripts/agent-eval/baseline.json 记录一致。
 * <p>不一致说明提示词或工具定义已变更但未重跑全量金标评估并更新基线。
 * 基线 status=not_run 时仍做版本比对，但不得把基线当作准确率达标证据。</p>
 */
class AgentVersionBaselineTest extends AbstractApiTest {

    @Autowired
    private AgentPromptTemplate promptTemplate;
    @Autowired
    private AgentToolRegistry toolRegistry;
    @Autowired
    private AgentProperties agentProperties;

    @Test
    void currentVersionsMatchEvaluationBaseline() throws Exception {
        String promptVersion = promptTemplate.version(agentProperties.getPromptVersion());
        String toolSchemaVersion = toolRegistry.toolSchemaVersion();
        Path baselinePath = locateBaseline();
        JsonNode baseline = new ObjectMapper().readTree(Files.readString(baselinePath, StandardCharsets.UTF_8));
        String recordedPrompt = baseline.path("promptVersion").asText("");
        String recordedTools = baseline.path("toolSchemaVersion").asText("");

        assertTrue(!recordedPrompt.isBlank() && !recordedTools.isBlank(),
                "评估基线缺少版本记录：" + baselinePath);
        String hint = "提示词或工具定义已变更：请重跑全量金标评估（node scripts/agent-eval/run-agent-eval.mjs "
                + "--fixtures scripts/agent-eval/fixtures.seed.json --update-baseline）更新基线。"
                + "当前 promptVersion=" + promptVersion + "，基线=" + recordedPrompt
                + "；当前 toolSchemaVersion=" + toolSchemaVersion + "，基线=" + recordedTools
                + "；基线文件=" + baselinePath;
        assertEquals(recordedPrompt, promptVersion, hint);
        assertEquals(recordedTools, toolSchemaVersion, hint);
    }

    private Path locateBaseline() {
        Path dir = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 5 && dir != null; i++) {
            Path candidate = dir.resolve("scripts").resolve("agent-eval").resolve("baseline.json");
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            dir = dir.getParent();
        }
        return fail("缺少评估基线 scripts/agent-eval/baseline.json");
    }
}
