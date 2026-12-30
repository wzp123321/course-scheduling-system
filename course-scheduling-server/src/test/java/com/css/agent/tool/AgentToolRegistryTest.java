package com.css.agent.tool;

import com.css.agent.config.AgentProperties;
import com.css.agent.policy.AgentArea;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工具注册表（tasks 3.1）：JSON Schema 注册、READ_ONLY/PREPARE/GUIDE、区域白名单、teacherId 声明与重名拒绝。
 */
class AgentToolRegistryTest {

    private final ToolSchemaValidator validator = new ToolSchemaValidator();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private AgentProperties properties() {
        AgentProperties properties = new AgentProperties();
        properties.setToolSchemaVersion("teacher-tools-test-v1");
        return properties;
    }

    private AgentTool tool(String name, AgentToolGroup group, ToolType type, Set<AgentArea> areas, ObjectNode schema) {
        return new AgentTool(name, "标题-" + name, "说明", group, type, areas, schema,
                (ctx, args) -> ToolOutcome.success(JsonNodeFactory.instance.objectNode()));
    }

    private ObjectNode emptyProps() {
        return objectMapper.createObjectNode();
    }

    private AgentToolRegistry registry(AgentToolProvider... providers) {
        return new AgentToolRegistry(List.of(providers), validator, properties());
    }

    private AgentToolProvider provider(AgentTool... tools) {
        return () -> List.of(tools);
    }

    @Test
    void registersProvidersAndFiltersByAreaAndType() {
        AgentTool adminRead = tool("student_search", AgentToolGroup.STUDENT, ToolType.READ_ONLY,
                EnumSet.of(AgentArea.ADMIN), AgentToolSchemas.emptySchema());
        AgentTool bothPrepare = tool("student_create_prepare", AgentToolGroup.STUDENT, ToolType.PREPARE,
                EnumSet.allOf(AgentArea.class), AgentToolSchemas.emptySchema());
        AgentTool guide = tool("guide_student_pause", AgentToolGroup.GUIDANCE, ToolType.GUIDE,
                EnumSet.of(AgentArea.ADMIN), AgentToolSchemas.emptySchema());
        AgentToolRegistry registry = registry(provider(adminRead, bothPrepare), provider(guide));
        registry.validate();

        assertTrue(registry.find("student_search").isPresent());
        assertTrue(registry.find("nope").isEmpty());
        assertNotNull(registry.find(guide.name()).orElse(null));
        assertEquals(3, registry.all().size());
        assertEquals("teacher-tools-test-v1", registry.toolSchemaVersion());

        assertEquals(List.of("guide_student_pause", "student_create_prepare", "student_search"),
                registry.forArea(AgentArea.ADMIN).stream().map(AgentTool::name).toList());
        assertEquals(List.of("student_create_prepare"),
                registry.forArea(AgentArea.WORKBENCH).stream().map(AgentTool::name).toList());
        assertEquals(List.of("student_create_prepare"),
                registry.byType(AgentArea.ADMIN, ToolType.PREPARE).stream().map(AgentTool::name).toList());
        assertEquals(List.of("student_search"),
                registry.byType(AgentArea.ADMIN, ToolType.READ_ONLY).stream().map(AgentTool::name).toList());
        assertTrue(registry.byType(AgentArea.WORKBENCH, ToolType.GUIDE).isEmpty());
    }

    @Test
    void duplicateNamesAndInvalidDefinitionsAreRejectedAtStartup() {
        AgentTool a = tool("dup_tool", AgentToolGroup.STUDENT, ToolType.READ_ONLY, Set.of(AgentArea.ADMIN),
                AgentToolSchemas.emptySchema());
        AgentTool b = tool("dup_tool", AgentToolGroup.STUDENT, ToolType.READ_ONLY, Set.of(AgentArea.ADMIN),
                AgentToolSchemas.emptySchema());
        AgentToolRegistry duplicate = registry(provider(a, b));
        IllegalStateException dup = assertThrows(IllegalStateException.class, duplicate::validate);
        assertTrue(dup.getMessage().contains("重复"));

        // 区域为空
        AgentTool noArea = tool("no_area", AgentToolGroup.STUDENT, ToolType.READ_ONLY, Set.of(),
                AgentToolSchemas.emptySchema());
        assertThrows(IllegalStateException.class, () -> registry(provider(noArea)).validate());

        // schema 声明 teacherId
        ObjectNode props = objectMapper.createObjectNode();
        AgentToolSchemas.prop(props, "teacherId", AgentToolSchemas.id());
        AgentTool withTeacher = tool("leak_teacher", AgentToolGroup.STUDENT, ToolType.PREPARE, Set.of(AgentArea.ADMIN),
                AgentToolSchemas.schema(props, "teacherId"));
        IllegalStateException teacher = assertThrows(IllegalStateException.class,
                () -> registry(provider(withTeacher)).validate());
        assertTrue(teacher.getMessage().contains("teacherId"));

        // schema 允许未知字段
        ObjectNode loose = AgentToolSchemas.emptySchema();
        loose.put("additionalProperties", true);
        AgentTool looseTool = tool("loose_tool", AgentToolGroup.STUDENT, ToolType.READ_ONLY,
                Set.of(AgentArea.ADMIN), loose);
        assertThrows(IllegalStateException.class, () -> registry(provider(looseTool)).validate());

        // 非法名称
        AgentTool badName = tool("Bad-Name", AgentToolGroup.STUDENT, ToolType.READ_ONLY,
                Set.of(AgentArea.ADMIN), AgentToolSchemas.emptySchema());
        assertThrows(IllegalStateException.class, () -> registry(provider(badName)).validate());
    }

    @Test
    void emptyRegistryIsValid() {
        AgentToolRegistry registry = registry();
        registry.validate();
        assertFalse(registry.find("x").isPresent());
        assertTrue(registry.all().isEmpty());
        assertTrue(registry.forArea(null).isEmpty());
        assertTrue(registry.byType(AgentArea.ADMIN, null).isEmpty());
    }

    @Test
    void derivesToolSchemaVersionFromDefinitionsWhenNotConfigured() {
        AgentTool search = tool("student_search", AgentToolGroup.STUDENT, ToolType.READ_ONLY,
                EnumSet.of(AgentArea.ADMIN), AgentToolSchemas.emptySchema());
        AgentTool get = tool("student_get", AgentToolGroup.STUDENT, ToolType.READ_ONLY,
                EnumSet.of(AgentArea.ADMIN, AgentArea.WORKBENCH), AgentToolSchemas.emptySchema());

        AgentToolRegistry forward = new AgentToolRegistry(List.of(provider(search, get)), validator,
                new AgentProperties());
        AgentToolRegistry reversed = new AgentToolRegistry(List.of(provider(get, search)), validator,
                new AgentProperties());

        String version = forward.toolSchemaVersion();
        assertTrue(version.matches("teacher-tools-[0-9a-f]{8}"), "派生版本格式不符: " + version);
        assertEquals(version, reversed.toolSchemaVersion(), "工具注册顺序不得影响指纹");
    }

    @Test
    void toolSchemaVersionChangesWhenDefinitionChanges() {
        ObjectNode schemaOne = schemaWithOrder("a", "b");
        ObjectNode schemaReordered = schemaWithOrder("b", "a");
        AgentTool tool = new AgentTool("student_search", "学生检索", "说明一", AgentToolGroup.STUDENT,
                ToolType.READ_ONLY, EnumSet.of(AgentArea.ADMIN), schemaOne,
                (ctx, args) -> ToolOutcome.success(JsonNodeFactory.instance.objectNode()));
        AgentTool sameKeysReordered = new AgentTool("student_search", "学生检索", "说明一", AgentToolGroup.STUDENT,
                ToolType.READ_ONLY, EnumSet.of(AgentArea.ADMIN), schemaReordered,
                (ctx, args) -> ToolOutcome.success(JsonNodeFactory.instance.objectNode()));
        AgentTool changedDescription = new AgentTool("student_search", "学生检索", "说明二", AgentToolGroup.STUDENT,
                ToolType.READ_ONLY, EnumSet.of(AgentArea.ADMIN), schemaOne,
                (ctx, args) -> ToolOutcome.success(JsonNodeFactory.instance.objectNode()));

        AgentProperties properties = new AgentProperties();
        String base = new AgentToolRegistry(List.of(provider(tool)), validator, properties).toolSchemaVersion();
        assertEquals(base, new AgentToolRegistry(List.of(provider(sameKeysReordered)), validator, properties)
                        .toolSchemaVersion(),
                "schema 字段书写顺序不同但内容等价时指纹必须一致");
        assertNotEquals(base, new AgentToolRegistry(List.of(provider(changedDescription)), validator, properties)
                .toolSchemaVersion(), "工具说明变化必须改变指纹");
    }

    private ObjectNode schemaWithOrder(String first, String second) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("type", "object");
        ObjectNode properties = root.putObject("properties");
        properties.putObject(first).put("type", "string");
        properties.putObject(second).put("type", "string");
        root.put("additionalProperties", false);
        return root;
    }
}
