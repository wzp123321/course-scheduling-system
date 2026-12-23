package com.css.agent.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * 无供应商 usage 时的保守估算：每 4 个 BMP 字符计 1 token（向上取整），
 * 每个工具 schema 另加 32 token。仅用于配额计数，不用于业务判断。
 */
public final class AgentTokenEstimator {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private AgentTokenEstimator() {
    }

    public static int estimate(Object value) {
        if (value == null) {
            return 0;
        }
        String text;
        if (value instanceof String s) {
            text = s;
        } else {
            try {
                text = MAPPER.writeValueAsString(value);
            } catch (JsonProcessingException e) {
                return 0;
            }
        }
        int chars = text.codePointCount(0, text.length());
        return (chars + 3) / 4;
    }

    /** 估算一次请求的 prompt token（消息 + 工具 schema + 固定协议开销）。 */
    public static int estimatePrompt(AgentModelRequest request) {
        if (request == null) {
            return 0;
        }
        int tokens = 8;
        if (request.messages() != null) {
            for (AgentModelMessage message : request.messages()) {
                tokens += 4;
                tokens += estimate(message.content());
                tokens += estimate(message.toolCalls());
            }
        }
        if (request.tools() != null) {
            tokens += 32 * request.tools().size();
            tokens += estimate(request.tools());
        }
        return tokens;
    }
}
