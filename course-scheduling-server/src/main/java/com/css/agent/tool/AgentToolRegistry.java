package com.css.agent.tool;

import com.css.agent.config.AgentContentFingerprint;
import com.css.agent.config.AgentProperties;
import com.css.agent.policy.AgentArea;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 工具注册表：构造时收集所有 {@link AgentToolProvider}，启动时校验名称唯一、类型/分组/区域非空、
 * schema 合法、additionalProperties=false、不允许 teacherId/teacher_id 属性。不动态注册。
 * <p>工具 schema 版本默认由全部已注册工具定义（名称、标题、说明、分组、类型、区域、参数 schema）的
 * 规范化内容指纹派生，格式 {@code teacher-tools-<8位十六进制>}；显式配置非空白时以覆盖值为准。</p>
 */
@Component
public class AgentToolRegistry {

    private static final Pattern NAME_PATTERN = Pattern.compile("^[a-z][a-z0-9_]{1,63}$");
    /** 工具 schema 版本前缀。 */
    public static final String VERSION_PREFIX = "teacher-tools-";
    private static final ObjectMapper CANONICAL_MAPPER = new ObjectMapper();

    private final Map<String, AgentTool> toolsByName;
    private final List<AgentTool> allTools;
    private final ToolSchemaValidator schemaValidator;
    private final AgentProperties properties;
    private final String derivedToolSchemaVersion;
    private final List<String> validationErrors = new ArrayList<>();

    public AgentToolRegistry(List<AgentToolProvider> providers, ToolSchemaValidator schemaValidator,
                             AgentProperties properties) {
        this.schemaValidator = schemaValidator;
        this.properties = properties;
        Map<String, AgentTool> byName = new LinkedHashMap<>();
        List<AgentTool> all = new ArrayList<>();
        if (providers != null) {
            for (AgentToolProvider provider : providers) {
                if (provider == null) {
                    continue;
                }
                List<AgentTool> provided = provider.tools();
                if (provided == null) {
                    continue;
                }
                for (AgentTool tool : provided) {
                    if (tool == null) {
                        validationErrors.add("provider " + provider.getClass().getSimpleName() + " 返回了 null 工具");
                        continue;
                    }
                    if (tool.name() != null && byName.containsKey(tool.name())) {
                        validationErrors.add("工具名称重复: " + tool.name());
                        continue;
                    }
                    if (tool.name() != null) {
                        byName.put(tool.name(), tool);
                    }
                    all.add(tool);
                }
            }
        }
        this.toolsByName = Collections.unmodifiableMap(byName);
        this.allTools = List.copyOf(all);
        this.derivedToolSchemaVersion = fingerprint(this.allTools);
    }

    /** 启动时校验全部工具定义；不合法直接阻止上下文启动。 */
    @PostConstruct
    public void validate() {
        List<String> errors = new ArrayList<>(validationErrors);
        for (AgentTool tool : allTools) {
            if (tool.name() == null || !NAME_PATTERN.matcher(tool.name()).matches()) {
                errors.add("非法工具名: " + tool.name());
            }
            if (tool.title() == null || tool.title().isBlank()) {
                errors.add("工具缺少标题: " + tool.name());
            }
            if (tool.description() == null || tool.description().isBlank()) {
                errors.add("工具缺少说明: " + tool.name());
            }
            if (tool.group() == null) {
                errors.add("工具缺少分组: " + tool.name());
            }
            if (tool.type() == null) {
                errors.add("工具缺少类型: " + tool.name());
            }
            if (tool.areas() == null || tool.areas().isEmpty() || tool.areas().stream().anyMatch(java.util.Objects::isNull)) {
                errors.add("工具缺少区域白名单: " + tool.name());
            }
            if (tool.handler() == null) {
                errors.add("工具缺少处理器: " + tool.name());
            }
            if (tool.inputSchema() == null) {
                errors.add("工具缺少 inputSchema: " + tool.name());
            } else {
                for (String schemaError : schemaValidator.validateSchema(tool.inputSchema())) {
                    errors.add("工具 " + tool.name() + " schema 非法: " + schemaError);
                }
            }
        }
        if (!errors.isEmpty()) {
            throw new IllegalStateException("工具注册表校验失败: " + String.join("; ", errors));
        }
    }

    public Optional<AgentTool> find(String name) {
        return name == null ? Optional.empty() : Optional.ofNullable(toolsByName.get(name));
    }

    public List<AgentTool> all() {
        return allTools;
    }

    /** 当前区域可用工具（按名称排序，供状态接口/模型工具列表使用）。 */
    public List<AgentTool> forArea(AgentArea area) {
        if (area == null) {
            return List.of();
        }
        return allTools.stream()
                .filter(tool -> tool.areas() != null && tool.areas().contains(area))
                .sorted(Comparator.comparing(AgentTool::name))
                .toList();
    }

    public List<AgentTool> byType(AgentArea area, ToolType type) {
        if (type == null) {
            return List.of();
        }
        return forArea(area).stream().filter(tool -> tool.type() == type).toList();
    }

    /** 工具 schema 版本：显式覆盖优先，否则取已注册工具定义内容指纹（写入 run / 参与 revision）。 */
    public String toolSchemaVersion() {
        String override = properties.getToolSchemaVersion();
        if (override == null || override.isBlank()) {
            return derivedToolSchemaVersion;
        }
        return override.trim();
    }

    public Set<String> names() {
        return toolsByName.keySet();
    }

    /** 按工具名排序后拼接各工具定义并计算内容指纹；schema 递归排序键名，消除同义不同序的噪声。 */
    private static String fingerprint(List<AgentTool> tools) {
        List<AgentTool> sorted = new ArrayList<>(tools == null ? List.of() : tools);
        sorted.sort(Comparator.comparing(tool -> tool.name() == null ? "" : tool.name()));
        StringBuilder text = new StringBuilder();
        for (AgentTool tool : sorted) {
            text.append("name:").append(nullToEmpty(tool.name())).append('\n');
            text.append("title:").append(nullToEmpty(tool.title())).append('\n');
            text.append("description:").append(nullToEmpty(tool.description())).append('\n');
            text.append("group:").append(tool.group() == null ? "" : tool.group().name()).append('\n');
            text.append("type:").append(tool.type() == null ? "" : tool.type().name()).append('\n');
            text.append("areas:").append(areasText(tool.areas())).append('\n');
            text.append("schema:").append(canonicalJson(tool.inputSchema())).append('\n');
            text.append("---\n");
        }
        return VERSION_PREFIX + AgentContentFingerprint.shortSha256(text.toString());
    }

    private static String areasText(Set<AgentArea> areas) {
        if (areas == null) {
            return "";
        }
        return areas.stream()
                .filter(java.util.Objects::nonNull)
                .map(AgentArea::code)
                .sorted()
                .reduce((left, right) -> left + "," + right)
                .orElse("");
    }

    /** 规范 JSON：对象键名递归排序、无多余空白；用于消除字段书写顺序造成的指纹漂移。 */
    private static String canonicalJson(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "null";
        }
        if (node.isObject()) {
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            Collections.sort(names);
            StringBuilder text = new StringBuilder("{");
            for (int i = 0; i < names.size(); i++) {
                if (i > 0) {
                    text.append(',');
                }
                text.append(quote(names.get(i))).append(':').append(canonicalJson(node.get(names.get(i))));
            }
            return text.append('}').toString();
        }
        if (node.isArray()) {
            StringBuilder text = new StringBuilder("[");
            for (int i = 0; i < node.size(); i++) {
                if (i > 0) {
                    text.append(',');
                }
                text.append(canonicalJson(node.get(i)));
            }
            return text.append(']').toString();
        }
        try {
            return CANONICAL_MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            return node.toString();
        }
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String nullToEmpty(String text) {
        return text == null ? "" : text;
    }
}
