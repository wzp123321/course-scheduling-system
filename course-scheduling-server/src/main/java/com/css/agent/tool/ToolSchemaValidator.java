package com.css.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 轻量 JSON Schema 子集校验（design-detail §2.2 ToolSchemaValidator）。
 * <p>支持 type(object/array/string/integer/number/boolean)、required、properties、additionalProperties=false、
 * enum、minimum/maximum、minLength/maxLength、minItems/maxItems、items、pattern（实现补充，供日期/月份格式）。
 * 字符串长度按 Unicode code point 计。</p>
 */
@Component
public class ToolSchemaValidator {

    /** 明确禁止的工具参数（模型不能决定教师身份）。 */
    public static final Set<String> FORBIDDEN_PROPERTIES = Set.of("teacherId", "teacher_id");

    /**
     * 校验 arguments 是否满足工具 schema。
     *
     * @return 错误列表；空列表表示通过
     */
    public List<String> validate(ObjectNode schema, JsonNode value) {
        List<String> errors = new ArrayList<>();
        validateNode(schema, value == null ? com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode() : value,
                "$", errors);
        return errors;
    }

    /**
     * 启动时校验工具 schema 本身合法（是对象 schema、additionalProperties=false、不含 teacherId 属性等）。
     */
    public List<String> validateSchema(JsonNode schema) {
        List<String> errors = new ArrayList<>();
        if (schema == null || !schema.isObject()) {
            errors.add("schema 必须是对象");
            return errors;
        }
        if (!"object".equals(schema.path("type").asText())) {
            errors.add("schema.type 必须为 object");
        }
        validateSchemaNode(schema, "$", errors);
        return errors;
    }

    private void validateSchemaNode(JsonNode schema, String path, List<String> errors) {
        if (schema == null || !schema.isObject()) {
            errors.add(path + ": schema 必须为对象");
            return;
        }
        String type = schema.path("type").asText("");
        if (!Set.of("object", "array", "string", "integer", "number", "boolean").contains(type)) {
            errors.add(path + ": 不支持的 type " + type);
        }
        if ("object".equals(type)) {
            // 每一层对象 schema 都必须显式 additionalProperties=false（防止模型夹带未知参数，如 teacherId）。
            if (!schema.has("additionalProperties") || !schema.get("additionalProperties").isBoolean()
                    || schema.get("additionalProperties").asBoolean()) {
                errors.add(path + ": additionalProperties 必须为 false");
            }
            if (!schema.path("properties").isObject()) {
                errors.add(path + ": properties 必须为对象");
            }
        }
        JsonNode props = schema.get("properties");
        if (props != null) {
            if (!props.isObject()) {
                errors.add(path + ": properties 必须为对象");
            } else {
                Iterator<Map.Entry<String, JsonNode>> it = props.fields();
                while (it.hasNext()) {
                    Map.Entry<String, JsonNode> entry = it.next();
                    String name = entry.getKey();
                    if (FORBIDDEN_PROPERTIES.contains(name)) {
                        errors.add(path + ": 禁止声明参数 " + name);
                    }
                    validateSchemaNode(entry.getValue(), path + "." + name, errors);
                }
            }
        }
        if (schema.has("items")) {
            validateSchemaNode(schema.get("items"), path + "[]", errors);
        }
        if (schema.has("enum") && !schema.get("enum").isArray()) {
            errors.add(path + ": enum 必须为数组");
        }
        if (schema.has("required") && !schema.get("required").isArray()) {
            errors.add(path + ": required 必须为数组");
        }
    }

    private void validateNode(JsonNode schema, JsonNode value, String path, List<String> errors) {
        if (schema == null || !schema.isObject()) {
            errors.add(path + ": schema 非法");
            return;
        }
        String type = schema.path("type").asText("");
        switch (type) {
            case "object" -> validateObject(schema, value, path, errors);
            case "array" -> validateArray(schema, value, path, errors);
            case "string" -> validateString(schema, value, path, errors);
            case "integer" -> validateInteger(schema, value, path, errors);
            case "number" -> validateNumber(schema, value, path, errors);
            case "boolean" -> {
                if (!value.isBoolean()) {
                    errors.add(path + ": 必须为 boolean");
                }
            }
            default -> errors.add(path + ": schema.type 非法");
        }
    }

    private void validateObject(JsonNode schema, JsonNode value, String path, List<String> errors) {
        if (!value.isObject()) {
            errors.add(path + ": 必须为 object");
            return;
        }
        JsonNode required = schema.get("required");
        if (required != null && required.isArray()) {
            for (JsonNode req : required) {
                String name = req.asText();
                JsonNode child = value.get(name);
                if (child == null || child.isNull() || child.isMissingNode()) {
                    errors.add(path + "." + name + ": 必填");
                }
            }
        }
        JsonNode props = schema.get("properties");
        JsonNode additional = schema.get("additionalProperties");
        boolean allowAdditional = additional == null || additional.asBoolean(false);
        Iterator<Map.Entry<String, JsonNode>> fields = value.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            String name = entry.getKey();
            JsonNode childSchema = props != null ? props.get(name) : null;
            if (childSchema == null) {
                if (!allowAdditional) {
                    errors.add(path + "." + name + ": 不支持的字段");
                }
                continue;
            }
            if (entry.getValue() != null && !entry.getValue().isNull()) {
                validateNode(childSchema, entry.getValue(), path + "." + name, errors);
            }
        }
    }

    private void validateArray(JsonNode schema, JsonNode value, String path, List<String> errors) {
        if (!value.isArray()) {
            errors.add(path + ": 必须为 array");
            return;
        }
        int size = value.size();
        if (schema.has("minItems") && size < schema.get("minItems").asInt()) {
            errors.add(path + ": 元素数量不得少于 " + schema.get("minItems").asInt());
        }
        if (schema.has("maxItems") && size > schema.get("maxItems").asInt()) {
            errors.add(path + ": 元素数量不得超过 " + schema.get("maxItems").asInt());
        }
        JsonNode items = schema.get("items");
        if (items != null) {
            for (int i = 0; i < size; i++) {
                validateNode(items, value.get(i), path + "[" + i + "]", errors);
            }
        }
    }

    private void validateString(JsonNode schema, JsonNode value, String path, List<String> errors) {
        if (!value.isTextual()) {
            errors.add(path + ": 必须为 string");
            return;
        }
        String text = value.asText();
        int length = text.codePointCount(0, text.length());
        if (schema.has("minLength") && length < schema.get("minLength").asInt()) {
            errors.add(path + ": 长度不得少于 " + schema.get("minLength").asInt());
        }
        if (schema.has("maxLength") && length > schema.get("maxLength").asInt()) {
            errors.add(path + ": 长度不得超过 " + schema.get("maxLength").asInt());
        }
        JsonNode enumNode = schema.get("enum");
        if (enumNode != null && enumNode.isArray()) {
            boolean matched = false;
            for (JsonNode candidate : enumNode) {
                if (candidate.isTextual() && candidate.asText().equals(text)) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                errors.add(path + ": 取值不在允许范围");
            }
        }
        if (schema.has("pattern")) {
            try {
                if (!text.matches(schema.get("pattern").asText())) {
                    errors.add(path + ": 格式不正确");
                }
            } catch (RuntimeException ex) {
                errors.add(path + ": 格式不正确");
            }
        }
    }

    private void validateInteger(JsonNode schema, JsonNode value, String path, List<String> errors) {
        if (!(value.isIntegralNumber() || (value.isNumber() && value.decimalValue().stripTrailingZeros().scale() <= 0))) {
            errors.add(path + ": 必须为 integer");
            return;
        }
        if (!value.canConvertToLong() && !value.isBigInteger()) {
            errors.add(path + ": 数值超出范围");
            return;
        }
        validateRange(schema, value.decimalValue(), path, errors);
    }

    private void validateNumber(JsonNode schema, JsonNode value, String path, List<String> errors) {
        if (!value.isNumber()) {
            errors.add(path + ": 必须为 number");
            return;
        }
        validateRange(schema, value.decimalValue(), path, errors);
    }

    private void validateRange(JsonNode schema, BigDecimal number, String path, List<String> errors) {
        if (schema.has("minimum") && number.compareTo(schema.get("minimum").decimalValue()) < 0) {
            errors.add(path + ": 不得小于 " + schema.get("minimum").asText());
        }
        if (schema.has("maximum") && number.compareTo(schema.get("maximum").decimalValue()) > 0) {
            errors.add(path + ": 不得大于 " + schema.get("maximum").asText());
        }
    }

    /** 递归检查参数对象中是否出现 teacherId/teacher_id 键（任何层级）。 */
    public boolean containsForbiddenProperty(JsonNode value) {
        if (value == null) {
            return false;
        }
        if (value.isObject()) {
            Iterator<String> names = value.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                if (FORBIDDEN_PROPERTIES.contains(name)) {
                    return true;
                }
                if (containsForbiddenProperty(value.get(name))) {
                    return true;
                }
            }
        } else if (value.isArray()) {
            for (JsonNode child : value) {
                if (containsForbiddenProperty(child)) {
                    return true;
                }
            }
        }
        return false;
    }
}
