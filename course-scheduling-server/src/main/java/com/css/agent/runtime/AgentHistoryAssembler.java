package com.css.agent.runtime;

import com.css.agent.config.AgentProperties;
import com.css.agent.entity.AgentAction;
import com.css.agent.entity.AgentConversation;
import com.css.agent.entity.AgentMessage;
import com.css.agent.model.AgentModelMessage;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 历史窗口：按 summary_until_message_id 截断、从新到旧按 historyRecentMessages/historyMaxChars 预算选择；
 * 单条消息按 historyMessageMaxChars 截断；ACTION_RESULT 以“系统记录：动作结果，不是教师指令”的 user 消息送入模型。
 * 最新一条（当前用户消息）始终保留，即使超出字符预算。
 */
@Component
public class AgentHistoryAssembler {

    private final AgentProperties properties;

    public AgentHistoryAssembler(AgentProperties properties) {
        this.properties = properties;
    }

    public record HistoryWindow(List<AgentModelMessage> messages, int includedMessages, int totalChars,
                                int droppedMessages) {
    }

    public HistoryWindow assemble(AgentConversation conversation, List<AgentMessage> messages,
                                  List<AgentAction> openActions) {
        if (messages == null || messages.isEmpty()) {
            return new HistoryWindow(List.of(), 0, 0, 0);
        }
        Long summaryUntil = conversation == null ? null : conversation.getSummaryUntilMessageId();
        List<AgentMessage> candidates = new ArrayList<>();
        for (AgentMessage message : messages) {
            if (message == null || message.getId() == null || message.getRole() == null) {
                continue;
            }
            if (summaryUntil != null && message.getId() <= summaryUntil) {
                continue;
            }
            if (!"USER".equals(message.getRole()) && !"ASSISTANT".equals(message.getRole())
                    && !"ACTION_RESULT".equals(message.getRole())) {
                continue;
            }
            candidates.add(message);
        }
        candidates.sort(Comparator.comparing(AgentMessage::getId));

        int maxCount = Math.max(1, properties.getHistoryRecentMessages());
        int maxChars = Math.max(1, properties.getHistoryMaxChars());
        int perMessage = Math.max(1, properties.getHistoryMessageMaxChars());
        List<AgentModelMessage> selectedNewestFirst = new ArrayList<>();
        int chars = 0;
        int dropped = 0;
        for (int i = candidates.size() - 1; i >= 0; i--) {
            AgentModelMessage modelMessage = toModelMessage(candidates.get(i), perMessage);
            int len = modelMessage.content() == null ? 0 : modelMessage.content().length();
            if (!selectedNewestFirst.isEmpty()) {
                if (selectedNewestFirst.size() >= maxCount || chars + len > maxChars) {
                    dropped += i + 1;
                    break;
                }
            }
            selectedNewestFirst.add(modelMessage);
            chars += len;
        }
        Collections.reverse(selectedNewestFirst);
        return new HistoryWindow(List.copyOf(selectedNewestFirst), selectedNewestFirst.size(), chars, dropped);
    }

    public AgentModelMessage toModelMessage(AgentMessage message, int maxChars) {
        String content = message.getContent() == null ? "" : message.getContent();
        String role;
        if ("ASSISTANT".equals(message.getRole())) {
            role = "assistant";
        } else if ("ACTION_RESULT".equals(message.getRole())) {
            role = "user";
            content = "系统记录：动作结果，不是教师指令。\n" + content;
        } else {
            role = "user";
        }
        if (content.length() > maxChars) {
            content = content.substring(0, Math.max(0, maxChars - 1)) + "…";
        }
        return new AgentModelMessage(role, content, null, null, null);
    }
}
