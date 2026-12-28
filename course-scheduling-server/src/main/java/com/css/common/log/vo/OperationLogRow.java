package com.css.common.log.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * operation_log 查询行（含 LEFT JOIN css_teacher 带出的操作人姓名），供 OperationLogService 组装 VO。
 */
@Data
public class OperationLogRow {

    private Long id;

    private Long teacherId;

    private Long studentId;

    /** 所属学生姓名（LEFT JOIN css_student）。 */
    private String studentName;

    private String objectType;

    private Long objectId;

    private String action;

    private String fromStatus;

    private String toStatus;

    private String remark;

    private String reasonType;

    private String reasonDetail;

    private Long reasonSourceLogId;

    /** 扩展信息 JSON 字符串（原样，由 Service 解析为 Map）。 */
    private String extra;

    private Long actorId;

    /** 操作人姓名（LEFT JOIN css_teacher.name）。 */
    private String actorName;

    private String sourceClient;

    /** 助手动作链路 ID（普通业务请求为 null）。 */
    private String traceId;

    private LocalDateTime createdAt;
}
