package com.css.agent.config;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 系统提示词模板：启动时加载 {@code agent/system-prompt.txt} 并规范化，提供模板正文与内容指纹派生的提示版本。
 * <p>派生版本格式 {@code teacher-agent-<8位十六进制>}，只与规范化后的模板内容有关；
 * 显式配置 {@code app.agent.prompt-version} 非空白时以覆盖值为准。</p>
 */
@Component
public class AgentPromptTemplate {

    /** 提示词资源路径。 */
    public static final String RESOURCE_PATH = "agent/system-prompt.txt";
    /** 派生提示版本前缀。 */
    public static final String VERSION_PREFIX = "teacher-agent-";

    private final String template;
    private final String derivedVersion;

    public AgentPromptTemplate() {
        this(load(RESOURCE_PATH));
    }

    AgentPromptTemplate(String rawTemplate) {
        this.template = AgentContentFingerprint.normalize(rawTemplate);
        this.derivedVersion = derivedVersionOf(this.template);
    }

    /** 规范化后的模板正文（LF 换行、无末尾空白）。 */
    public String template() {
        return template;
    }

    /** 内容指纹派生的提示版本。 */
    public String derivedVersion() {
        return derivedVersion;
    }

    /** 解析生效版本：显式覆盖非空白时取覆盖值，否则取派生值。 */
    public String version(String override) {
        if (override == null || override.isBlank()) {
            return derivedVersion;
        }
        return override.trim();
    }

    /** 按给定原始模板内容计算派生版本（不依赖 Spring，供测试与校验使用）。 */
    public static String derivedVersionOf(String rawTemplate) {
        String normalized = AgentContentFingerprint.normalize(rawTemplate);
        return VERSION_PREFIX + AgentContentFingerprint.shortSha256(normalized);
    }

    private static String load(String path) {
        try {
            return new String(new ClassPathResource(path).getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("缺少助手提示词资源: " + path, e);
        }
    }
}
