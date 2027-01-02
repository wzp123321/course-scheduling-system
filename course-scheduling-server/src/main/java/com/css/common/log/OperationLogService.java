package com.css.common.log;

import com.css.common.enums.BillStatus;
import com.css.common.enums.LessonStatus;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.RefundPendingStatus;
import com.css.common.enums.RefundStatus;
import com.css.common.enums.SourceClient;
import com.css.common.enums.StudentStatus;
import com.css.common.dict.DictItemVO;
import com.css.common.dict.DictService;
import com.css.common.dict.DictType;
import com.css.common.file.UploadUrlSigner;
import com.css.common.log.entity.Attachment;
import com.css.common.log.vo.AttachmentVO;
import com.css.common.log.vo.OperationLogRow;
import com.css.common.log.vo.OperationLogVO;
import com.css.common.web.BizException;
import com.css.common.web.PageResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 操作记录查询（backend-design §2.4）：
 * <ul>
 *   <li>{@link #listByObject}：按对象维度倒序，供课次/收费单/退费单详情内嵌 operationLogs，不单独暴露 HTTP；</li>
 *   <li>{@link #pageByStudent}：按学生维度合并倒序分页，HTTP 入口为 GET /api/students/{id}/operation-logs；</li>
 *   <li>{@link #pageGlobal}：按教师隔离的全局组合筛选倒序分页，HTTP 入口为 GET /api/operation-logs。</li>
 * </ul>
 */
@Slf4j
@Service
public class OperationLogService {

    private static final TypeReference<LinkedHashMap<String, Object>> EXTRA_TYPE = new TypeReference<>() {
    };

    private final OperationLogMapper operationLogMapper;
    private final AttachmentMapper attachmentMapper;
    private final ObjectMapper objectMapper;
    private final DictService dictService;
    private final UploadUrlSigner uploadUrlSigner;

    public OperationLogService(OperationLogMapper operationLogMapper,
                               AttachmentMapper attachmentMapper,
                               ObjectMapper objectMapper,
                               DictService dictService,
                               UploadUrlSigner uploadUrlSigner) {
        this.operationLogMapper = operationLogMapper;
        this.attachmentMapper = attachmentMapper;
        this.objectMapper = objectMapper;
        this.dictService = dictService;
        this.uploadUrlSigner = uploadUrlSigner;
    }

    /**
     * 按对象维度查询操作记录（倒序 created_at DESC, id DESC），调用方已完成对象归属校验。
     */
    public List<OperationLogVO> listByObject(OperationObjectType type, Long objectId, Long teacherId) {
        if (type == null || objectId == null || teacherId == null) {
            throw new IllegalArgumentException("type/objectId/teacherId 不能为空");
        }
        List<OperationLogRow> rows = operationLogMapper.selectRows(teacherId, null, type.getCode(), objectId, 0, null);
        return assemble(rows);
    }

    /**
     * 按学生维度合并查询操作记录（倒序分页）。
     * <p>学生存在性与归属先经 OperationLogMapper 自定义 SQL 校验（css_student 限定 teacher_id），
     * 不存在或跨教师统一 40401；common 包不依赖 student 业务包。</p>
     */
    public PageResult<OperationLogVO> pageByStudent(Long studentId, Long teacherId, OperationObjectType filter,
                                                    int page, int size) {
        if (studentId == null || teacherId == null) {
            throw new IllegalArgumentException("studentId/teacherId 不能为空");
        }
        if (page < 1) {
            throw BizException.param("page", "页码必须大于等于 1");
        }
        if (size < 1 || size > 100) {
            throw BizException.param("size", "每页条数必须在 1 到 100 之间");
        }
        if (operationLogMapper.countOwnedStudent(studentId, teacherId) <= 0) {
            throw BizException.notFound("学生");
        }
        String typeCode = filter == null ? null : filter.getCode();
        long total = operationLogMapper.countRows(teacherId, studentId, typeCode, null);
        if (total == 0L) {
            return PageResult.of(List.of(), 0L, page, size);
        }
        long offsetLong = (long) (page - 1) * size;
        int offset = (int) Math.min(offsetLong, Integer.MAX_VALUE);
        List<OperationLogRow> rows = operationLogMapper.selectRows(teacherId, studentId, typeCode, null, offset, size);
        return PageResult.of(assemble(rows), total, page, size);
    }

    /** 全局操作记录组合筛选条件（teacherId 由登录态传入，不接受客户端指定）。 */
    public record OperationLogQuery(
            Long teacherId, Long studentId,
            OperationObjectType objectType, OperationAction action, SourceClient sourceClient,
            Long actorId, LocalDate fromDate, LocalDate toDate, String keyword,
            int page, int size) {
    }

    /**
     * 全局操作记录查询（按 teacherId 强制隔离，倒序分页，组合筛选均可空）。
     * 时间范围按东八区自然日闭区间处理；keyword 对 remark 做 LIKE 匹配并转义通配符。
     */
    public PageResult<OperationLogVO> pageGlobal(OperationLogQuery q) {
        if (q == null || q.teacherId() == null) {
            throw new IllegalArgumentException("teacherId 不能为空");
        }
        if (q.page() < 1) {
            throw BizException.param("page", "页码必须大于等于 1");
        }
        if (q.size() < 1 || q.size() > 100) {
            throw BizException.param("size", "每页条数必须在 1 到 100 之间");
        }
        String objectType = q.objectType() == null ? null : q.objectType().getCode();
        String action = q.action() == null ? null : q.action().getCode();
        String sourceClient = q.sourceClient() == null ? null : q.sourceClient().getCode();
        LocalDateTime from = q.fromDate() == null ? null : q.fromDate().atStartOfDay();
        LocalDateTime to = q.toDate() == null ? null : q.toDate().atTime(LocalTime.MAX);
        String rawKeyword = q.keyword() == null ? null : q.keyword().trim();
        if (rawKeyword != null && rawKeyword.length() > 20) {
            throw BizException.param("keyword", "搜索关键字不能超过 20 个字符");
        }
        String keyword = rawKeyword == null || rawKeyword.isEmpty() ? null : escapeLike(rawKeyword);

        long total = operationLogMapper.countRowsFiltered(q.teacherId(), q.studentId(),
                objectType, null, action, sourceClient, q.actorId(), from, to, keyword);
        if (total == 0L) {
            return PageResult.of(List.of(), 0L, q.page(), q.size());
        }
        long offsetLong = (long) (q.page() - 1) * q.size();
        int offset = (int) Math.min(offsetLong, Integer.MAX_VALUE);
        List<OperationLogRow> rows = operationLogMapper.selectRowsFiltered(q.teacherId(), q.studentId(),
                objectType, null, action, sourceClient, q.actorId(), from, to, keyword, offset, q.size());
        return PageResult.of(assemble(rows), total, q.page(), q.size());
    }

    /** 转义 LIKE 通配符，配合 Mapper 的 ESCAPE '\'。 */
    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** 批量查附件并组装 VO（保持行顺序，附件按 id 升序）。 */
    private List<OperationLogVO> assemble(List<OperationLogRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<Long> logIds = new ArrayList<>(rows.size());
        for (OperationLogRow row : rows) {
            logIds.add(row.getId());
        }
        List<Attachment> attachments = attachmentMapper.selectByLogIds(logIds);
        Map<Long, List<AttachmentVO>> attachmentMap = new HashMap<>();
        if (attachments != null) {
            for (Attachment attachment : attachments) {
                attachmentMap.computeIfAbsent(attachment.getLogId(), key -> new ArrayList<>())
                        .add(new AttachmentVO(attachment.getId(), uploadUrlSigner.sign(attachment.getUrl())));
            }
        }
        Map<String, String> reasonLabels = new HashMap<>();
        for (DictItemVO item : dictService.items(DictType.ATTENDANCE_REASON)) {
            reasonLabels.put(item.code(), item.label());
        }
        List<OperationLogVO> result = new ArrayList<>(rows.size());
        for (OperationLogRow row : rows) {
            result.add(toVO(row, attachmentMap.getOrDefault(row.getId(), List.of()), reasonLabels));
        }
        return result;
    }

    private OperationLogVO toVO(OperationLogRow row, List<AttachmentVO> attachments,
                               Map<String, String> reasonLabels) {
        String objectType = row.getObjectType();
        return new OperationLogVO(
                row.getId(),
                row.getStudentId(),
                row.getStudentName(),
                objectType,
                OperationObjectType.labelOf(objectType),
                row.getObjectId(),
                row.getAction(),
                OperationAction.labelOf(row.getAction()),
                row.getFromStatus(),
                statusLabel(objectType, row.getFromStatus()),
                row.getToStatus(),
                statusLabel(objectType, row.getToStatus()),
                row.getRemark() == null ? "" : row.getRemark(),
                parseExtra(row.getExtra()),
                attachments,
                row.getActorId(),
                row.getActorName(),
                row.getSourceClient(),
                SourceClient.labelOf(row.getSourceClient()),
                row.getTraceId(),
                row.getCreatedAt(),
                row.getReasonType(),
                row.getReasonType() == null ? null
                        : reasonLabels.getOrDefault(row.getReasonType(), row.getReasonType()),
                row.getReasonDetail(),
                row.getReasonSourceLogId());
    }

    /**
     * from/to 状态标签按对象类型对应枚举计算（api-contract.md §1.7.18）：
     * LESSON→lessonStatus、BILL→billStatus、REFUND→refundStatus、REFUND_PENDING→refundPendingStatus、STUDENT→studentStatus；
     * null 返回 null，未知 code 返回原 code。
     */
    private static String statusLabel(String objectType, String statusCode) {
        if (objectType == null || statusCode == null) {
            return null;
        }
        OperationObjectType type = objectTypeOrNull(objectType);
        if (type == null) {
            return statusCode;
        }
        return switch (type) {
            case LESSON -> LessonStatus.labelOf(statusCode);
            case BILL -> BillStatus.labelOf(statusCode);
            case REFUND -> RefundStatus.labelOf(statusCode);
            case REFUND_PENDING -> RefundPendingStatus.labelOf(statusCode);
            case STUDENT -> StudentStatus.labelOf(statusCode);
        };
    }

    private static OperationObjectType objectTypeOrNull(String code) {
        for (OperationObjectType value : OperationObjectType.values()) {
            if (value.getCode().equals(code)) {
                return value;
            }
        }
        return null;
    }

    /** EXTRA JSON 字符串解析为 Map；null/空白或解析失败返回 null（不抛异常）。 */
    private Map<String, Object> parseExtra(String extra) {
        if (extra == null || extra.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(extra, EXTRA_TYPE);
        } catch (JsonProcessingException ex) {
            log.debug("操作记录 extra 不是合法 JSON 对象，按 null 处理: {}", extra);
            return null;
        }
    }
}
