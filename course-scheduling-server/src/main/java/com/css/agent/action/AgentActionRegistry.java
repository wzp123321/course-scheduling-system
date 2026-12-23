package com.css.agent.action;

import com.css.agent.policy.AgentArea;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 可执行动作定义登记：按 kind + area 查找，启动时校验完整性与唯一性。 */
@Component
public class AgentActionRegistry {

    private final Map<ActionKind, ExecutableActionDefinition<?>> definitions = new EnumMap<>(ActionKind.class);

    public AgentActionRegistry(List<ExecutableActionDefinition<?>> all) {
        List<ExecutableActionDefinition<?>> list = all == null ? List.of() : all;
        List<String> problems = new ArrayList<>();
        for (ExecutableActionDefinition<?> def : list) {
            if (def.kind() == null || !def.kind().executable()) {
                problems.add("非可执行 kind 的 definition: " + (def.kind() == null ? "null" : def.kind().name()));
                continue;
            }
            if (definitions.putIfAbsent(def.kind(), def) != null) {
                problems.add("重复 definition: " + def.kind().name());
            }
            Set<AgentArea> areas = def.areas();
            if (areas == null || areas.isEmpty()) {
                problems.add("definition 缺少 area: " + def.kind().name());
            } else if (!def.kind().areas().containsAll(areas)) {
                problems.add("definition area 超出 kind 声明: " + def.kind().name());
            }
            if (def.payloadType() == null) {
                problems.add("definition 缺少 payloadType: " + def.kind().name());
            }
        }
        for (ActionKind kind : ActionKind.executableKinds()) {
            if (!definitions.containsKey(kind)) {
                problems.add("缺少可执行动作定义: " + kind.name());
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Agent 动作定义校验失败: " + String.join("; ", problems));
        }
    }

    public ExecutableActionDefinition<?> require(ActionKind kind, AgentArea area) {
        return require(kind);
    }

    public ExecutableActionDefinition<?> require(ActionKind kind) {
        ExecutableActionDefinition<?> def = kind == null ? null : definitions.get(kind);
        if (def == null) {
            throw new IllegalArgumentException("未注册的可执行动作: " + kind);
        }
        return def;
    }

    public ExecutableActionDefinition<?> find(ActionKind kind) {
        return kind == null ? null : definitions.get(kind);
    }

    public Set<ActionKind> registeredKinds() {
        return Set.copyOf(definitions.keySet());
    }
}
