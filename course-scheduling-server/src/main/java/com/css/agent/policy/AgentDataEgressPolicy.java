package com.css.agent.policy;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 数据出域/脱敏策略（design-detail §4.4）。
 * <p>默认字段级白名单：普通查询不返回电话/地址/备注原文；只有专用工具才返回原文，并由工具标记 sensitive。</p>
 */
@Component
public class AgentDataEgressPolicy {

    public static final String CATEGORY_STUDENT_CONTACT = "STUDENT_CONTACT";
    public static final String CATEGORY_STUDENT_REMARK = "STUDENT_REMARK";
    public static final String CATEGORY_LESSON_NOTE = "LESSON_NOTE";
    public static final String CATEGORY_OPERATION_REMARK = "OPERATION_REMARK";

    /** 允许读取敏感原文的专用工具。 */
    private static final Set<String> SENSITIVE_TOOLS = Set.of("student_contact_get", "student_remark_get",
            "lesson_note_get");

    /** 电话默认打码：138****1234。 */
    public String maskPhone(String phone) {
        if (phone == null) {
            return null;
        }
        String text = phone.trim();
        if (text.isEmpty()) {
            return "";
        }
        int length = text.codePointCount(0, text.length());
        if (length <= 4) {
            return "*".repeat(length);
        }
        if (length <= 7) {
            return text.substring(0, 1) + "****" + text.substring(text.offsetByCodePoints(0, length - 1));
        }
        int headEnd = text.offsetByCodePoints(0, 3);
        int tailStart = text.offsetByCodePoints(0, length - 4);
        return text.substring(0, headEnd) + "****" + text.substring(tailStart);
    }

    /** 地址默认仅前 6 字 + …。 */
    public String maskAddress(String address) {
        if (address == null) {
            return null;
        }
        String text = address.trim();
        if (text.isEmpty()) {
            return "";
        }
        int length = text.codePointCount(0, text.length());
        int keep = length <= 6 ? Math.min(2, length) : 6;
        return text.substring(0, text.offsetByCodePoints(0, keep)) + "…";
    }

    /** 截取前 max 个 Unicode 字符；超长追加省略号。 */
    public String snippet(String text, int max) {
        if (text == null) {
            return null;
        }
        if (max <= 0) {
            return "";
        }
        int length = text.codePointCount(0, text.length());
        if (length <= max) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, max)) + "…";
    }

    /** 本次工具调用是否属于"专用敏感工具"（必须由教师明确询问，运行时只允许这些工具返回敏感原文）。 */
    public boolean isSensitiveTool(String toolName, JsonNode arguments) {
        if (toolName == null) {
            return false;
        }
        if (SENSITIVE_TOOLS.contains(toolName)) {
            return true;
        }
        return "student_operation_logs".equals(toolName) && arguments != null
                && arguments.path("includeRemark").asBoolean(false);
    }

    /** 参数中是否显式请求了敏感字段（student_operation_logs.includeRemark）。 */
    public boolean explicitlyRequestsSensitive(JsonNode arguments) {
        return arguments != null && arguments.path("includeRemark").asBoolean(false);
    }

    public boolean isSensitiveCategory(String category) {
        return CATEGORY_STUDENT_CONTACT.equals(category) || CATEGORY_STUDENT_REMARK.equals(category)
                || CATEGORY_LESSON_NOTE.equals(category) || CATEGORY_OPERATION_REMARK.equals(category);
    }
}
