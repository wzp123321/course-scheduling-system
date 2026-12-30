package com.css.feedback.service;

import com.css.auth.entity.Teacher;
import com.css.auth.mapper.TeacherMapper;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.feedback.dto.FeedbackAssistRequest;
import com.css.feedback.dto.FeedbackCreateRequest;
import com.css.feedback.dto.FeedbackInboxQuery;
import com.css.feedback.dto.FeedbackInboxUpdateRequest;
import com.css.feedback.dto.FeedbackReplyRequest;
import com.css.feedback.config.FeedbackProperties;
import com.css.feedback.model.FeedbackRecord;
import com.css.feedback.model.FeedbackReply;
import com.css.feedback.vo.FeedbackAssistVO;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 使用反馈业务：用户提交/追加说明、开发者收件箱查看与状态回复闭环。
 */
@Service
public class FeedbackService {

    private static final Set<String> CATEGORIES = Set.of("BUG", "SUGGESTION", "OTHER");
    private static final Set<String> STATUSES = Set.of("NEW", "TRIAGED", "IN_PROGRESS", "RESOLVED", "CLOSED");

    private final FeedbackStore store;
    private final FeedbackAssistService assistService;
    private final TeacherMapper teacherMapper;
    private final FeedbackProperties properties;

    public FeedbackService(FeedbackStore store, FeedbackAssistService assistService, TeacherMapper teacherMapper,
                           FeedbackProperties properties) {
        this.store = store;
        this.assistService = assistService;
        this.teacherMapper = teacherMapper;
        this.properties = properties;
    }

    public FeedbackAssistVO assist(FeedbackAssistRequest req) {
        return assistService.assist(req == null ? new FeedbackAssistRequest(null, null, null) : req);
    }

    public FeedbackRecord create(Long teacherId, FeedbackCreateRequest req) {
        String category = normalizeCategory(req.category());
        String title = req.title().trim();
        String content = req.content().trim();
        Teacher teacher = teacherMapper.selectById(teacherId);
        LocalDateTime now = DateTimeUtil.now();
        FeedbackRecord record = new FeedbackRecord();
        record.setTeacherId(teacherId);
        record.setTeacherName(teacher == null || teacher.getName() == null ? "" : teacher.getName());
        record.setCategory(category);
        record.setTitle(title);
        record.setContent(content);
        record.setContact(trimToEmpty(req.contact()));
        record.setPageContext(trimToEmpty(req.pageContext()));
        record.setAiQuestions(cleanList(req.aiQuestions()));
        record.setAiAnswers(cleanList(req.aiAnswers()));
        record.setStatus("NEW");
        record.setDeveloperNote("");
        record.setReplies(new ArrayList<>());
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        return store.create(record);
    }

    public List<FeedbackRecord> listMine(Long teacherId) {
        return store.listAll().stream()
                .filter(record -> teacherId.equals(record.getTeacherId()))
                .toList();
    }

    public FeedbackRecord reply(Long teacherId, Long id, FeedbackReplyRequest req) {
        String content = req.content().trim();
        LocalDateTime now = DateTimeUtil.now();
        return store.update(id, record -> {
            if (!teacherId.equals(record.getTeacherId())) {
                throw BizException.of(ErrorCode.NOT_FOUND, "反馈不存在");
            }
            record.getReplies().add(new FeedbackReply("USER", content, now));
            record.setUpdatedAt(now);
            return record;
        });
    }

    public List<FeedbackRecord> inbox(String token, FeedbackInboxQuery query) {
        assertInboxToken(token);
        String rawKeyword = query == null ? null : query.keyword();
        if (rawKeyword != null && rawKeyword.trim().length() > 20) {
            throw BizException.param("keyword", "搜索关键字不能超过 20 个字符");
        }
        String status = query == null ? null : trimToNull(query.status());
        String category = query == null ? null : trimToNull(query.category());
        String keyword = query == null ? null : trimToNull(query.keyword());
        if (status != null && !STATUSES.contains(status)) {
            throw BizException.param("status", "反馈状态不合法");
        }
        if (category != null && !CATEGORIES.contains(category)) {
            throw BizException.param("category", "反馈类别不合法");
        }
        return store.listAll().stream()
                .filter(record -> status == null || status.equals(record.getStatus()))
                .filter(record -> category == null || category.equals(record.getCategory()))
                .filter(record -> keyword == null || matchesKeyword(record, keyword))
                .toList();
    }

    public FeedbackRecord updateInbox(String token, Long id, FeedbackInboxUpdateRequest req) {
        assertInboxToken(token);
        String status = req.status() == null ? "" : req.status().trim().toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(status)) {
            throw BizException.param("status", "反馈状态不合法");
        }
        String replyText = req.reply() == null ? "" : req.reply().trim();
        LocalDateTime now = DateTimeUtil.now();
        return store.update(id, record -> {
            record.setStatus(status);
            if (req.developerNote() != null) {
                record.setDeveloperNote(req.developerNote().trim());
            }
            if (!replyText.isEmpty()) {
                record.getReplies().add(new FeedbackReply("DEVELOPER", replyText, now));
            }
            record.setUpdatedAt(now);
            return record;
        });
    }

    private void assertInboxToken(String token) {
        String configured = properties.getDeveloperToken() == null ? "" : properties.getDeveloperToken();
        String supplied = token == null ? "" : token;
        boolean valid = !configured.isBlank() && MessageDigest.isEqual(
                sha256(configured.trim()), sha256(supplied));
        if (!valid) {
            throw BizException.of(ErrorCode.NOT_FOUND, "开发者收件箱口令无效或未配置");
        }
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String normalizeCategory(String category) {
        String normalized = category == null ? "" : category.trim().toUpperCase(Locale.ROOT);
        if (!CATEGORIES.contains(normalized)) {
            throw BizException.param("category", "反馈类别不合法");
        }
        return normalized;
    }

    private static boolean matchesKeyword(FeedbackRecord record, String keyword) {
        String lower = keyword.toLowerCase(Locale.ROOT);
        return contains(record.getTitle(), lower) || contains(record.getContent(), lower)
                || contains(record.getTeacherName(), lower);
    }

    private static boolean contains(String value, String lowerKeyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    private static List<String> cleanList(List<String> values) {
        List<String> result = new ArrayList<>();
        if (values == null) {
            return result;
        }
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                result.add(value.trim());
            }
        }
        return result;
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
