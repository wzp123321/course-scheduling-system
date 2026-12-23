package com.css.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 工具调用结果（design-detail §2.2）。
 *
 * @param ok             是否成功
 * @param data           白名单字段构造的 JSON 结果
 * @param error          失败时的结构化错误
 * @param truncated      是否被条数/字符上限截断
 * @param total          截断前的总条数（无列表语义时可为 null）
 * @param notice         给模型的提示（无数据/截断/隐私等）
 * @param sensitive      是否包含交给模型的敏感原文
 * @param dataCategories 数据类别（STUDENT_CONTACT/STUDENT_REMARK/LESSON_NOTE/OPERATION_REMARK）
 * @param objectIds      必要对象 ID（审计只记 ID）
 * @param clarify        澄清候选块（仅服务端生成）
 */
public record ToolOutcome(boolean ok, JsonNode data, ToolError error, boolean truncated, Long total,
                          String notice, boolean sensitive, Set<String> dataCategories, List<Long> objectIds,
                          ClarifyCandidateBlock clarify) {

    public ToolOutcome {
        dataCategories = dataCategories == null ? Set.of() : java.util.Collections.unmodifiableSet(new LinkedHashSet<>(dataCategories));
        objectIds = objectIds == null ? List.of() : List.copyOf(objectIds);
    }

    public static ToolOutcome success(JsonNode data) {
        return new ToolOutcome(true, data, null, false, null, null, false, Set.of(), List.of(), null);
    }

    public static ToolOutcome failure(ToolErrorCode code, String message) {
        return new ToolOutcome(false, null, new ToolError(code, message), false, null, null, false, Set.of(), List.of(), null);
    }

    public ToolOutcome withData(JsonNode newData) {
        return new ToolOutcome(ok, newData, error, truncated, total, notice, sensitive, dataCategories, objectIds, clarify);
    }

    public ToolOutcome withTruncated(boolean newTruncated, Long newTotal, String newNotice) {
        return new ToolOutcome(ok, data, error, newTruncated, newTotal, newNotice, sensitive, dataCategories, objectIds, clarify);
    }

    public ToolOutcome withTotal(Long newTotal) {
        return new ToolOutcome(ok, data, error, truncated, newTotal, notice, sensitive, dataCategories, objectIds, clarify);
    }

    public ToolOutcome withNotice(String newNotice) {
        return new ToolOutcome(ok, data, error, truncated, total, newNotice, sensitive, dataCategories, objectIds, clarify);
    }

    public ToolOutcome withSensitive(boolean newSensitive, Set<String> newCategories, List<Long> newObjectIds) {
        return new ToolOutcome(ok, data, error, truncated, total, notice, newSensitive, newCategories, newObjectIds, clarify);
    }

    public ToolOutcome withObjectIds(List<Long> newObjectIds) {
        return new ToolOutcome(ok, data, error, truncated, total, notice, sensitive, dataCategories, newObjectIds, clarify);
    }

    public ToolOutcome withClarify(ClarifyCandidateBlock newClarify) {
        return new ToolOutcome(ok, data, error, truncated, total, notice, sensitive, dataCategories, objectIds, newClarify);
    }
}
