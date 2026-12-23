package com.css.agent.context;

import com.css.agent.policy.AgentArea;
import com.css.agent.policy.AgentGuideRouteRegistry;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 页面上下文的语法归一化与白名单校验（不做业务归属查询，归属由 {@code AgentContextPolicy} 负责）。
 */
@Component
public class AgentContextNormalizer {

    private static final Pattern MONTH = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");
    private static final Pattern DATE = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$");

    /**
     * 语法校验/归一化；非法时抛 IllegalArgumentException（调用方映射为 40001）。
     */
    public AgentPageContext normalizeSyntax(AgentPageContext raw, AgentArea area, AgentGuideRouteRegistry routes) {
        AgentPageContext ctx = raw == null ? AgentPageContext.empty() : raw;
        if (ctx.hasUnknownFields()) {
            throw new IllegalArgumentException("页面上下文包含未知字段: " + ctx.unknownFields().keySet());
        }
        AgentPageContext normalized = AgentPageContext.empty();
        String routeName = trimToNull(ctx.getRouteName());
        if (routeName != null) {
            if (routeName.length() > 64) {
                throw new IllegalArgumentException("routeName 长度非法");
            }
            if (routes == null || !routes.allowsRoute(area, routeName)) {
                throw new IllegalArgumentException("当前区域不允许的 routeName");
            }
            normalized.setRouteName(routeName);
        }
        String month = trimToNull(ctx.getMonth());
        if (month != null) {
            if (!MONTH.matcher(month).matches()) {
                throw new IllegalArgumentException("month 必须为 YYYY-MM");
            }
            try {
                YearMonth.parse(month);
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException("month 必须为 YYYY-MM");
            }
            normalized.setMonth(month);
        }
        String date = trimToNull(ctx.getDate());
        if (date != null) {
            if (!DATE.matcher(date).matches()) {
                throw new IllegalArgumentException("date 必须为 YYYY-MM-DD");
            }
            try {
                LocalDate.parse(date);
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException("date 必须为 YYYY-MM-DD");
            }
            normalized.setDate(date);
        }
        normalized.setSubjectId(positive(ctx.getSubjectId(), "subjectId"));
        normalized.setStudentId(positive(ctx.getStudentId(), "studentId"));
        normalized.setLessonId(positive(ctx.getLessonId(), "lessonId"));
        normalized.setBillId(positive(ctx.getBillId(), "billId"));
        normalized.setRefundId(positive(ctx.getRefundId(), "refundId"));
        normalized.setRefundPendingId(positive(ctx.getRefundPendingId(), "refundPendingId"));
        return normalized;
    }

    private static Long positive(Long value, String field) {
        if (value == null) {
            return null;
        }
        if (value <= 0) {
            throw new IllegalArgumentException(field + " 必须为正整数");
        }
        return value;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 允许的上下文键（供测试/文档）。 */
    public static List<String> allowedKeys() {
        return List.of("routeName", "month", "date", "subjectId", "studentId", "lessonId", "billId", "refundId",
                "refundPendingId");
    }
}
