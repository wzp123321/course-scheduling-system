package com.css.agent.tool;

import com.css.agent.config.AgentProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工具结果整形（tasks 3.5）：数组截断、字符预算、truncated/total/notice。
 */
class ToolResultShaperTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private ToolResultShaper shaper(int maxItems, int maxChars) {
        AgentProperties properties = new AgentProperties();
        properties.setToolResultMaxItems(maxItems);
        properties.setToolResultMaxChars(maxChars);
        return new ToolResultShaper(properties, objectMapper);
    }

    private ObjectNode listData(int n) {
        ObjectNode data = objectMapper.createObjectNode();
        ArrayNode list = objectMapper.createArrayNode();
        for (int i = 0; i < n; i++) {
            ObjectNode item = objectMapper.createObjectNode();
            item.put("id", i + 1);
            item.put("name", "学生" + i);
            list.add(item);
        }
        data.set("list", list);
        data.put("total", n);
        return data;
    }

    @Test
    void withinLimitsIsReturnedUnchanged() {
        ToolOutcome outcome = ToolOutcome.success(listData(3));
        ToolOutcome shaped = shaper(10, 10_000).shape(outcome);
        assertSame(outcome, shaped);
        assertFalse(shaped.truncated());
    }

    @Test
    void arrayIsTrimmedToMaxItemsAndFlagged() {
        ToolOutcome outcome = ToolOutcome.success(listData(5)).withTotal(5L);
        ToolOutcome shaped = shaper(3, 100_000).shape(outcome);
        assertTrue(shaped.ok());
        assertTrue(shaped.truncated());
        assertEquals(5L, shaped.total());
        assertEquals(3, shaped.data().get("list").size());
        assertEquals(1, shaped.data().get("list").get(0).get("id").asInt());
        assertEquals(3, shaped.data().get("list").get(2).get("id").asInt());
        assertTrue(shaped.notice().contains("请缩小查询范围"));
    }

    @Test
    void totalIsInferredWhenNotProvided() {
        ToolOutcome shaped = shaper(2, 100_000).shape(ToolOutcome.success(listData(4)));
        assertTrue(shaped.truncated());
        assertEquals(4L, shaped.total());
    }

    @Test
    void charBudgetDropsTailItems() {
        ToolOutcome shaped = shaper(50, 400).shape(ToolOutcome.success(listData(20)));
        assertTrue(shaped.truncated());
        assertTrue(objectMapper.valueToTree(shaped.data()).toString().length() <= 400);
        int remaining = shaped.data().get("list").size();
        assertTrue(remaining > 0 && remaining < 20);
        assertTrue(shaped.notice().contains("共 20 条"));
    }

    @Test
    void dataWithoutArraysFallsBackToSmallMessage() {
        ObjectNode data = objectMapper.createObjectNode();
        data.put("text", "x".repeat(5000));
        ToolOutcome shaped = shaper(10, 200).shape(ToolOutcome.success(data));
        assertTrue(shaped.truncated());
        assertTrue(shaped.data().size() <= 3);
        assertTrue(shaped.data().has("message"));
        assertFalse(shaped.data().toString().contains("xxxx"));
    }

    @Test
    void failuresAndNullDataPassThrough() {
        ToolOutcome failure = ToolOutcome.failure(ToolErrorCode.INVALID_ARGUMENTS, "bad");
        assertSame(failure, shaper(1, 200).shape(failure));
        assertSame(null, shaper(1, 200).shape(null));
    }
}
