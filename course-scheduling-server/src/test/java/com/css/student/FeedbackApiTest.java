package com.css.student;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.context.TestPropertySource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用反馈：AI 辅助提问降级、教师提交与追加说明、收件箱口令保护及开发者状态回复闭环。
 */
@TestPropertySource(properties = {
        "app.feedback.dir=target/test-feedback",
        "app.feedback.developer-token=test-inbox-token"
})
class FeedbackApiTest extends StudentStateTestSupport {

    private static final String INBOX_TOKEN = "test-inbox-token";

    @BeforeEach
    @AfterEach
    void cleanFeedbackFiles() throws IOException {
        Path dir = Path.of("target/test-feedback");
        if (Files.exists(dir)) {
            try (Stream<Path> walk = Files.walk(dir)) {
                for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void feedbackAssistSubmitAndDeveloperClosedLoop() throws Exception {
        JsonNode assist = dataOf(postJson(TEACHER_A, "/api/feedback/assist",
                Map.of("category", "BUG", "title", "保存后学生不见了", "content", "排课后保存，刷新列表找不到学生"), SOURCE));
        assertFalse(assist.path("aiUsed").asBoolean());
        assertEquals(3, assist.path("questions").size());
        assertTrue(assist.path("notice").asText().contains("通用追问模板"));

        JsonNode created = dataOf(postJson(TEACHER_A, "/api/feedback", Map.of(
                "category", "BUG",
                "title", "保存后学生不见了",
                "content", "排课后保存，刷新列表找不到学生",
                "contact", "13800138000",
                "pageContext", "/admin/schedule",
                "aiQuestions", List.of("在哪一步操作后出现？", "期望结果是什么？"),
                "aiAnswers", List.of("保存排课后", "应仍在学生列表")), SOURCE));
        long id = created.path("id").asLong();
        assertEquals("NEW", created.path("status").asText());
        assertEquals("BUG", created.path("category").asText());
        assertEquals(2, created.path("aiQuestions").size());
        assertEquals(2, created.path("aiAnswers").size());
        assertTrue(id > 0);

        JsonNode mine = dataOf(postJson(TEACHER_A, "/api/feedback/mine", Map.of(), SOURCE));
        assertEquals(1, mine.size());
        assertEquals(id, mine.get(0).path("id").asLong());
        JsonNode otherMine = dataOf(postJson(TEACHER_B, "/api/feedback/mine", Map.of(), SOURCE));
        assertEquals(0, otherMine.size());

        assertCode(40401, postInbox(TEACHER_A, "/api/feedback/inbox/list", "wrong", Map.of()));
        assertCode(40401, postInbox(TEACHER_A, "/api/feedback/inbox/list", null, Map.of()));

        JsonNode inbox = dataOf(postInbox(TEACHER_A, "/api/feedback/inbox/list", INBOX_TOKEN,
                Map.of("status", "NEW")));
        assertEquals(1, inbox.size());
        assertEquals(id, inbox.get(0).path("id").asLong());

        JsonNode progressed = dataOf(postInbox(TEACHER_A, "/api/feedback/inbox/" + id + "/update",
                INBOX_TOKEN, Map.of(
                        "status", "IN_PROGRESS",
                        "developerNote", "已定位到列表刷新问题",
                        "reply", "我们正在排查，稍后同步结果")));
        assertEquals("IN_PROGRESS", progressed.path("status").asText());
        assertEquals("已定位到列表刷新问题", progressed.path("developerNote").asText());
        assertEquals(1, progressed.path("replies").size());
        assertEquals("DEVELOPER", progressed.path("replies").get(0).path("author").asText());

        assertCode(40401, postJson(TEACHER_B, "/api/feedback/" + id + "/reply",
                Map.of("content", "越权补充"), SOURCE));
        JsonNode replied = dataOf(postJson(TEACHER_A, "/api/feedback/" + id + "/reply",
                Map.of("content", "补充：只在切换月份后出现"), SOURCE));
        assertEquals(2, replied.path("replies").size());
        assertEquals("USER", replied.path("replies").get(1).path("author").asText());

        JsonNode resolved = dataOf(postInbox(TEACHER_A, "/api/feedback/inbox/" + id + "/update",
                INBOX_TOKEN, Map.of(
                        "status", "RESOLVED",
                        "developerNote", "已修复并验证",
                        "reply", "问题已修复，感谢反馈")));
        assertEquals("RESOLVED", resolved.path("status").asText());
        assertEquals(3, resolved.path("replies").size());
        assertEquals("DEVELOPER", resolved.path("replies").get(2).path("author").asText());

        JsonNode mineAfter = dataOf(postJson(TEACHER_A, "/api/feedback/mine", Map.of(), SOURCE));
        assertEquals("RESOLVED", mineAfter.get(0).path("status").asText());
        assertEquals(3, mineAfter.get(0).path("replies").size());
    }

    @Test
    void feedbackRejectsInvalidCategoryAndInvalidInboxUpdate() throws Exception {
        assertCode(40001, postJson(TEACHER_A, "/api/feedback", Map.of(
                "category", "UNKNOWN", "title", "测试", "content", "内容足够长"), SOURCE));

        JsonNode created = dataOf(postJson(TEACHER_A, "/api/feedback", Map.of(
                "category", "SUGGESTION", "title", "希望支持筛选", "content", "学生列表希望能按学科筛选"), SOURCE));
        long id = created.path("id").asLong();

        assertCode(40001, postInbox(TEACHER_A, "/api/feedback/inbox/" + id + "/update",
                INBOX_TOKEN, Map.of("status", "INVALID")));
        assertCode(40401, postInbox(TEACHER_A, "/api/feedback/inbox/" + (id + 999) + "/update",
                INBOX_TOKEN, Map.of("status", "TRIAGED")));
    }

    private MvcResult postInbox(long teacherId, String path, String token, Object body) throws Exception {
        MockHttpServletRequestBuilder builder = post(path)
                .header(HttpHeaders.AUTHORIZATION, bearer(teacherId))
                .header("X-Source-Client", SOURCE)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body).getBytes(StandardCharsets.UTF_8));
        if (token != null) {
            builder.header("X-Feedback-Inbox-Token", token);
        }
        return mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
    }
}
