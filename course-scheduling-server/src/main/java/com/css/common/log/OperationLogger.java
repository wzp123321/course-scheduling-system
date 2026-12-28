package com.css.common.log;

import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.log.dto.OperationWriteCommand;
import com.css.common.log.entity.OperationLog;
import com.css.common.security.SourceClientContext;
import com.css.common.trace.TraceContext;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 唯一写操作记录入口（backend-design §2.4）：插入 operation_log 并绑定附件。
 * <p>事务传播为 MANDATORY：必须加入调用方事务，业务回滚时操作记录不残留（D5/D10）。</p>
 */
@Component
public class OperationLogger {

    /** 单条操作记录最多绑定图片数。 */
    public static final int MAX_ATTACHMENTS = 3;

    /** remark 列长度上限（VARCHAR(500)）。 */
    public static final int REMARK_MAX_LENGTH = 500;

    private final OperationLogMapper operationLogMapper;
    private final AttachmentMapper attachmentMapper;

    public OperationLogger(OperationLogMapper operationLogMapper, AttachmentMapper attachmentMapper) {
        this.operationLogMapper = operationLogMapper;
        this.attachmentMapper = attachmentMapper;
    }

    /**
     * 写入一条操作记录并绑定附件（同一事务内）。
     *
     * @param cmd 写入命令
     * @return 新生成的 operation_log.id
     * @throws BizException 40001 附件超过 3 张；40401 附件不存在/非本人/已被绑定（外层事务回滚，记录不残留）
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Long write(OperationWriteCommand cmd) {
        if (cmd == null) {
            throw new IllegalArgumentException("OperationWriteCommand 不能为空");
        }
        Long teacherId = cmd.teacherId();
        OperationObjectType objectType = cmd.objectType();
        OperationAction action = cmd.action();
        if (teacherId == null || objectType == null || action == null || cmd.objectId() == null) {
            throw new IllegalArgumentException("teacherId/objectType/objectId/action 不能为空");
        }
        // 操作记录统一按学生维度查询：studentId 必须前置校验，避免落库时触发 NOT NULL/外键异常
        if (cmd.studentId() == null) {
            throw BizException.param("studentId", "studentId 不能为空");
        }

        // 1. 来源端：显式传入优先，否则取上下文（请求线程=请求头值，定时任务/无请求线程=SYSTEM）
        SourceClient sourceClient = cmd.sourceClient() != null ? cmd.sourceClient() : SourceClientContext.current();
        if (sourceClient == null) {
            throw new IllegalStateException("sourceClient 不能为空");
        }

        // 2. 附件前置校验：去重后最多 3 张（先校验再落库，避免异常被上层捕获时残留记录）
        List<Long> distinctIds = distinctAttachmentIds(cmd.attachmentIds());
        if (distinctIds.size() > MAX_ATTACHMENTS) {
            throw BizException.param("attachmentIds", "最多上传 3 张图片");
        }

        // 3. 插入操作记录（remark 截断到 500 字符内；actorId = 数据所属教师 ID）
        OperationLog log = new OperationLog();
        log.setTeacherId(teacherId);
        log.setStudentId(cmd.studentId());
        log.setObjectType(objectType.getCode());
        log.setObjectId(cmd.objectId());
        log.setAction(action.getCode());
        log.setFromStatus(cmd.fromStatus());
        log.setToStatus(cmd.toStatus());
        log.setRemark(truncate(cmd.remark(), REMARK_MAX_LENGTH));
        log.setReasonType(cmd.reasonType());
        log.setReasonDetail(cmd.reasonDetail());
        log.setReasonSourceLogId(cmd.reasonSourceLogId());
        log.setExtra(cmd.extra());
        log.setActorId(teacherId);
        log.setSourceClient(sourceClient.getCode());
        // 链路 ID：仅从服务端 ThreadLocal 取；普通请求未设置时写入 null（列可空）
        log.setTraceId(TraceContext.get());
        log.setCreatedAt(DateTimeUtil.now().withNano(0));
        operationLogMapper.insert(log);
        Long logId = log.getId();

        // 4. 绑定附件：仅本人且未绑定的附件有效，影响行数不等即 40401（外层事务回滚，记录不残留）
        if (!distinctIds.isEmpty()) {
            int bound = attachmentMapper.bindToLog(logId, teacherId, distinctIds);
            if (bound != distinctIds.size()) {
                throw BizException.notFound("附件");
            }
        }
        return logId;
    }

    /** 去重并过滤 null，保持原顺序。 */
    private static List<Long> distinctAttachmentIds(List<Long> attachmentIds) {
        if (attachmentIds == null || attachmentIds.isEmpty()) {
            return List.of();
        }
        Set<Long> distinct = new LinkedHashSet<>();
        for (Long id : attachmentIds) {
            if (id != null) {
                distinct.add(id);
            }
        }
        return new ArrayList<>(distinct);
    }

    /** remark 为空时存空串（列 NOT NULL）；超长截断到 maxLength 字符内。 */
    private static String truncate(String text, int maxLength) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return text.length() > maxLength ? text.substring(0, maxLength) : text;
    }
}
