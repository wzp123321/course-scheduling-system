package com.css.agent.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 提示词版本派生单测（纯单测，不启动 Spring）：规范化稳定性、指纹格式、覆盖优先、模板不含动态段。
 */
class AgentPromptTemplateTest {

    @Test
    void derivesVersionFromNormalizedContent() {
        AgentPromptTemplate lf = new AgentPromptTemplate("规则A\n规则B\n");
        AgentPromptTemplate crlf = new AgentPromptTemplate("规则A\r\n规则B   \r\n\r\n");
        assertEquals(lf.derivedVersion(), crlf.derivedVersion(), "换行与末尾空白差异不得改变指纹");
        assertTrue(lf.derivedVersion().matches("teacher-agent-[0-9a-f]{8}"), lf.derivedVersion());
        assertEquals(lf.derivedVersion(), AgentPromptTemplate.derivedVersionOf("规则A\n规则B"));
    }

    @Test
    void differentContentProducesDifferentVersion() {
        assertNotEquals(AgentPromptTemplate.derivedVersionOf("规则一"),
                AgentPromptTemplate.derivedVersionOf("规则二"));
    }

    @Test
    void explicitOverrideWins() {
        AgentPromptTemplate template = new AgentPromptTemplate("规则");
        assertEquals(template.derivedVersion(), template.version(null));
        assertEquals(template.derivedVersion(), template.version("   "));
        assertEquals("teacher-agent-test-v2", template.version(" teacher-agent-test-v2 "));
    }

    @Test
    void bundledPromptHasNoDynamicSections() {
        AgentPromptTemplate template = new AgentPromptTemplate();
        String text = template.template();
        assertTrue(text.contains("{{promptVersion}}"));
        assertTrue(text.contains("{{today}}"));
        assertTrue(text.contains("{{timezone}}"));
        assertTrue(text.contains("{{areaLabel}}"));
        assertTrue(text.contains("{{area}}"));
        assertFalse(text.contains("{{summary}}"), "摘要不得再拼入 system 模板");
        assertFalse(text.contains("{{pendingActions}}"), "未终态动作不得再拼入 system 模板");
        assertFalse(text.contains("{{candidates}}"), "澄清候选不得再拼入 system 模板");
        assertFalse(text.contains("{{pageContext}}"), "页面上下文不得再拼入 system 模板");
        assertFalse(text.contains("\r"), "模板应已规范化为 LF 换行");
        assertTrue(template.derivedVersion().matches("teacher-agent-[0-9a-f]{8}"));
    }
}
