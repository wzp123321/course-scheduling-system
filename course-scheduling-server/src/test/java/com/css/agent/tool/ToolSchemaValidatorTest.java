package com.css.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工具 JSON Schema 校验（tasks 3.1）：必填/未知字段/类型/范围/长度（Unicode 字符）/数组/teacherId 禁止。
 */
class ToolSchemaValidatorTest {

    private final ToolSchemaValidator validator = new ToolSchemaValidator();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private ObjectNode schema() {
        ObjectNode props = AgentToolSchemas.prop(new ObjectMapper().createObjectNode(), "studentId", AgentToolSchemas.id());
        AgentToolSchemas.prop(props, "name", AgentToolSchemas.string(1, 3));
        AgentToolSchemas.prop(props, "month", AgentToolSchemas.month());
        AgentToolSchemas.prop(props, "status", AgentToolSchemas.enumeration("ACTIVE", "PAUSED"));
        AgentToolSchemas.prop(props, "ids", AgentToolSchemas.idArray(2));
        return AgentToolSchemas.schema(props, "studentId");
    }

    private JsonNode json(String text) throws Exception {
        return objectMapper.readTree(text);
    }

    private List<String> errors(String json) throws Exception {
        return validator.validate(schema(), json(json));
    }

    @Test
    void validArgumentsPassAndEmptyArgumentsMissingRequired() throws Exception {
        assertTrue(errors("{\"studentId\":1,\"name\":\"张三\",\"month\":\"2026-12\",\"status\":\"ACTIVE\",\"ids\":[1,2]}").isEmpty());
        List<String> missing = errors("{}");
        assertEquals(1, missing.size());
        assertTrue(missing.get(0).contains("studentId"));
        assertTrue(missing.get(0).contains("必填"));
    }

    @Test
    void unknownFieldsTeacherIdAreRejected() throws Exception {
        List<String> unknown = errors("{\"studentId\":1,\"teacherId\":9}");
        assertFalse(unknown.isEmpty());
        assertTrue(unknown.get(0).contains("不支持的字段"));
        // 即使 JSON 里只有 teacherId，也被拒绝（不因隐私字段被静默忽略）
        assertFalse(validator.validate(schema(), json("{\"studentId\":1,\"teacher_id\":9}")).isEmpty());
    }

    @Test
    void typesRangesFormatsAndUnicodeLengthAreChecked() throws Exception {
        assertFalse(errors("{\"studentId\":0}").isEmpty());
        assertFalse(errors("{\"studentId\":\"1\"}").isEmpty());
        assertFalse(errors("{\"studentId\":1.5}").isEmpty());
        assertFalse(errors("{\"studentId\":1,\"month\":\"2026-1\"}").isEmpty());
        assertFalse(errors("{\"studentId\":1,\"month\":\"2026-13\"}").isEmpty());
        assertFalse(errors("{\"studentId\":1,\"status\":\"CLOSED\"}").isEmpty());
        // 3 个 emoji = 3 个 Unicode code point <= 3，应通过；4 个应拒绝
        assertTrue(errors("{\"studentId\":1,\"name\":\"\\uD83D\\uDE00\\uD83D\\uDE00\\uD83D\\uDE00\"}").isEmpty());
        assertFalse(errors("{\"studentId\":1,\"name\":\"\\uD83D\\uDE00\\uD83D\\uDE00\\uD83D\\uDE00\\uD83D\\uDE00\"}").isEmpty());
        assertFalse(errors("{\"studentId\":1,\"name\":\"\"}").isEmpty());
    }

    @Test
    void arraysEnforceItemsRangeAndTypes() throws Exception {
        assertFalse(errors("{\"studentId\":1,\"ids\":[]}").isEmpty());
        assertFalse(errors("{\"studentId\":1,\"ids\":[1,2,3]}").isEmpty());
        assertFalse(errors("{\"studentId\":1,\"ids\":[1,\"x\"]}").isEmpty());
        assertTrue(errors("{\"studentId\":1,\"ids\":[1,2]}").isEmpty());
    }

    @Test
    void schemaItselfMustBeStrictAndFreeOfTeacherId() {
        assertTrue(validator.validateSchema(schema()).isEmpty());

        ObjectNode loose = schema();
        loose.put("additionalProperties", true);
        assertFalse(validator.validateSchema(loose).isEmpty());

        ObjectNode withTeacher = new ObjectMapper().createObjectNode();
        AgentToolSchemas.prop(withTeacher, "teacherId", AgentToolSchemas.id());
        ObjectNode bad = AgentToolSchemas.schema(withTeacher, "teacherId");
        assertTrue(validator.validateSchema(bad).stream().anyMatch(e -> e.contains("teacherId")));

        ObjectNode unsupported = new ObjectMapper().createObjectNode();
        unsupported.put("type", "object");
        unsupported.put("additionalProperties", false);
        ObjectNode props = unsupported.putObject("properties");
        props.putObject("x").put("type", "string").put("pattern", "^a$");
        assertTrue(validator.validateSchema(unsupported).isEmpty());
        props.putObject("y").put("type", "object").put("additionalProperties", false);
        assertFalse(validator.validateSchema(unsupported).isEmpty());
    }

    @Test
    void forbiddenPropertyIsDetectedRecursively() throws Exception {
        assertTrue(validator.containsForbiddenProperty(json("{\"a\":{\"b\":[{\"teacherId\":1}]}}")));
        assertTrue(validator.containsForbiddenProperty(json("{\"teacher_id\":1}")));
        assertFalse(validator.containsForbiddenProperty(json("{\"studentId\":1,\"teacherName\":\"x\"}")));
    }
}
