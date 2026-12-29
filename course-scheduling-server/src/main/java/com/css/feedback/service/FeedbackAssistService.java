package com.css.feedback.service;

import com.css.agent.config.AgentAvailability;
import com.css.agent.config.AgentProperties;
import com.css.agent.model.AgentModelClient;
import com.css.agent.model.AgentModelMessage;
import com.css.agent.model.AgentModelRequest;
import com.css.agent.model.AgentModelResponse;
import com.css.feedback.dto.FeedbackAssistRequest;
import com.css.feedback.vo.FeedbackAssistVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * AI 辅助提问：模型可用时由模型生成追问；未配置或调用失败时退回通用追问模板，保证反馈提交不被阻塞。
 */
@Service
public class FeedbackAssistService {

    private static final String SYSTEM_PROMPT = """
            你是教务产品的反馈整理助手。根据用户填写的反馈类别、标题和描述，
            提出 3 个最能帮助开发者复现问题或理解需求的中文追问，问题要具体、简短、一次只问一件事。
            只返回 JSON：{"questions":["问题1","问题2","问题3"]}，不要输出其他文字。
            """;

    private final AgentAvailability availability;
    private final AgentProperties agentProperties;
    private final AgentModelClient modelClient;
    private final ObjectMapper objectMapper;

    public FeedbackAssistService(AgentAvailability availability, AgentProperties agentProperties,
                                 AgentModelClient modelClient, ObjectMapper objectMapper) {
        this.availability = availability;
        this.agentProperties = agentProperties;
        this.modelClient = modelClient;
        this.objectMapper = objectMapper;
    }

    public FeedbackAssistVO assist(FeedbackAssistRequest req) {
        String category = safe(req.category());
        String title = safe(req.title());
        String content = safe(req.content());
        if (availability.available()) {
            try {
                String userPrompt = "类别：" + category + "\n标题：" + title + "\n描述：" + content;
                AgentModelResponse response = modelClient.complete(new AgentModelRequest(
                        agentProperties.getModel(),
                        List.of(AgentModelMessage.system(SYSTEM_PROMPT), AgentModelMessage.user(userPrompt)),
                        List.of(), null, 300, 0.2));
                List<String> parsed = parseQuestions(response == null ? null : response.content());
                if (!parsed.isEmpty()) {
                    return new FeedbackAssistVO(parsed, true, "AI 已根据你的描述生成 " + parsed.size() + " 个追问，可按需补充回答。");
                }
            } catch (RuntimeException ignored) {
                // 模型不可用或响应格式异常时退回模板提问
            }
        }
        return new FeedbackAssistVO(fallbackQuestions(category), false,
                "AI 服务暂不可用，已使用通用追问模板；补充回答后仍可正常提交反馈。");
    }

    private List<String> parseQuestions(String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        String text = content.trim();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstNewline >= 0 && lastFence > firstNewline) {
                text = text.substring(firstNewline + 1, lastFence).trim();
            }
        }
        try {
            JsonNode root = objectMapper.readTree(text);
            JsonNode array = root.isArray() ? root : root.path("questions");
            if (!array.isArray()) {
                return List.of();
            }
            List<String> questions = new ArrayList<>();
            for (JsonNode node : array) {
                String question = node.isTextual() ? node.asText().trim() : "";
                if (!question.isEmpty()) {
                    questions.add(question);
                }
                if (questions.size() >= 3) {
                    break;
                }
            }
            return questions;
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private static List<String> fallbackQuestions(String category) {
        if ("BUG".equalsIgnoreCase(category)) {
            return List.of(
                    "问题发生在哪个页面、哪一步操作之后？",
                    "你期望看到什么结果，实际看到了什么？",
                    "这个问题能稳定复现吗？如果可以，请描述复现步骤或出现频率。");
        }
        if ("SUGGESTION".equalsIgnoreCase(category)) {
            return List.of(
                    "这个建议主要想解决什么使用场景或困难？",
                    "如果只能优先实现一部分，你最希望先得到什么？",
                    "目前你用什么替代做法？它哪里不够方便？");
        }
        return List.of(
                "请补充问题或建议发生的具体页面与使用场景。",
                "这件事目前对你的排课、收费或学生管理有什么影响？",
                "你期望系统最终如何处理或反馈？");
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
