package com.css.agent.tool;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 工具 JSON Schema 构造工具：所有工具只使用 {@link ToolSchemaValidator} 支持的子集：
 * type(object/array/string/integer/number/boolean)、required、properties、additionalProperties=false、
 * enum、minimum/maximum、minLength/maxLength、minItems/maxItems、items。
 */
public final class AgentToolSchemas {

    /** 月份：YYYY-MM。 */
    public static final String MONTH_PATTERN = "^\\d{4}-(0[1-9]|1[0-2])$";
    /** 日期：YYYY-MM-DD（日历有效性由处理器校验）。 */
    public static final String DATE_PATTERN = "^\\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$";
    /** 时间：HH:mm。 */
    public static final String TIME_PATTERN = "^([01]\\d|2[0-3]):[0-5]\\d$";

    private AgentToolSchemas() {
    }

    private static ObjectNode object() {
        return JsonNodeFactory.instance.objectNode();
    }

    /** 设置一个属性并返回同一 ObjectNode（避免 ObjectNode.set 的泛型返回类型在链式调用中丢失）。 */
    public static ObjectNode prop(ObjectNode properties, String name, com.fasterxml.jackson.databind.JsonNode schema) {
        properties.set(name, schema);
        return properties;
    }

    /** 空对象 schema（无入参工具）。 */
    public static ObjectNode emptySchema() {
        return schema(object(), new String[0]);
    }

    /**
     * 对象 schema：type=object、properties、required、additionalProperties=false。
     */
    public static ObjectNode schema(ObjectNode properties, String... required) {
        ObjectNode schema = object();
        schema.put("type", "object");
        schema.set("properties", properties == null ? object() : properties);
        ArrayNode requiredNode = schema.putArray("required");
        if (required != null) {
            for (String field : required) {
                requiredNode.add(field);
            }
        }
        schema.put("additionalProperties", false);
        return schema;
    }

    public static ObjectNode string(int minLength, int maxLength) {
        ObjectNode node = object();
        node.put("type", "string");
        node.put("minLength", minLength);
        node.put("maxLength", maxLength);
        return node;
    }

    public static ObjectNode patternString(int minLength, int maxLength, String pattern) {
        ObjectNode node = string(minLength, maxLength);
        node.put("pattern", pattern);
        return node;
    }

    public static ObjectNode enumeration(String... values) {
        ObjectNode node = object();
        node.put("type", "string");
        ArrayNode enumNode = node.putArray("enum");
        for (String value : values) {
            enumNode.add(value);
        }
        return node;
    }

    public static ObjectNode integer(long minimum, long maximum) {
        ObjectNode node = object();
        node.put("type", "integer");
        node.put("minimum", minimum);
        node.put("maximum", maximum);
        return node;
    }

    public static ObjectNode number(double minimum, double maximum) {
        ObjectNode node = object();
        node.put("type", "number");
        node.put("minimum", minimum);
        node.put("maximum", maximum);
        return node;
    }

    public static ObjectNode bool() {
        ObjectNode node = object();
        node.put("type", "boolean");
        return node;
    }

    public static ObjectNode array(ObjectNode items, int minItems, int maxItems) {
        ObjectNode node = object();
        node.put("type", "array");
        node.set("items", items);
        node.put("minItems", minItems);
        node.put("maxItems", maxItems);
        return node;
    }

    /** 对象 ID（integer >= 1）。 */
    public static ObjectNode id() {
        return integer(1, Long.MAX_VALUE);
    }

    /** 可选字符串（空串允许；用于档案可空文本字段）。 */
    public static ObjectNode optionalString(int maxLength) {
        return string(0, maxLength);
    }

    public static ObjectNode month() {
        return patternString(7, 7, MONTH_PATTERN);
    }

    public static ObjectNode date() {
        return patternString(10, 10, DATE_PATTERN);
    }

    public static ObjectNode time() {
        return patternString(5, 5, TIME_PATTERN);
    }

    public static ObjectNode page() {
        return integer(1, 1_000_000);
    }

    /** 列表 size：1..20（设计统一上限）。 */
    public static ObjectNode size() {
        return integer(1, 20);
    }

    public static ObjectNode idArray(int maxItems) {
        return array(id(), 1, maxItems);
    }
}
