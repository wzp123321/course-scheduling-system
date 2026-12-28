package com.css.common.log.vo;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 操作记录展示对象（api-contract.md §1.6，字段名与契约逐项对齐）。
 */
public record OperationLogVO(
        Long id,
        Long studentId,
        String studentName,
        String objectType,
        String objectTypeLabel,
        Long objectId,
        String action,
        String actionLabel,
        String fromStatus,
        String fromStatusLabel,
        String toStatus,
        String toStatusLabel,
        String remark,
        Map<String, Object> extra,
        List<AttachmentVO> attachments,
        Long actorId,
        String actorName,
        String sourceClient,
        String sourceClientLabel,
        String traceId,
        LocalDateTime createdAt,
        String reasonType,
        String reasonTypeLabel,
        String reasonDetail,
        Long reasonSourceLogId) {
}
