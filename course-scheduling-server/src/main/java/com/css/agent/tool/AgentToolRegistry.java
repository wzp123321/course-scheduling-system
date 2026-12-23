package com.css.agent.tool;

import com.css.agent.config.AgentProperties;
import com.css.agent.policy.AgentArea;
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
 */
@Component
public class AgentToolRegistry {

    private static final Pattern NAME_PATTERN = Pattern.compile("^[a-z][a-z0-9_]{1,63}$");

    private final Map<String, AgentTool> toolsByName;
    private final List<AgentTool> allTools;
    private final ToolSchemaValidator schemaValidator;
    private final AgentProperties properties;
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

    /** 工具 schema 版本（来自 AgentProperties，写入 run / 参与 revision）。 */
    public String toolSchemaVersion() {
        return properties.getToolSchemaVersion();
    }

    public Set<String> names() {
        return toolsByName.keySet();
    }
}
