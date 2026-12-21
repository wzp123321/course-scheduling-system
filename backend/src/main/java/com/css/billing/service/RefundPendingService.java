package com.css.billing.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.css.billing.dto.RefundPendingQuery;
import com.css.billing.dto.RefundPendingTransferRequest;
import com.css.billing.entity.RefundPending;
import com.css.billing.mapper.RefundPendingMapper;
import com.css.billing.vo.RefundPendingVO;
import com.css.common.config.JacksonConfig;
import com.css.common.enums.DeductionState;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.RefundPendingStatus;
import com.css.common.enums.SourceClient;
import com.css.common.log.OperationLogger;
import com.css.common.log.dto.OpMeta;
import com.css.common.log.dto.OperationWriteCommand;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.common.web.PageResult;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 未挂账退款（tasks 6.6 生成 / 6.7 接口，api-contract.md §11）。
 */
@Service
public class RefundPendingService {

    private final RefundPendingMapper refundPendingMapper;
    private final LessonMapper lessonMapper;
    private final OperationLogger operationLogger;
    private final BillingSupport support;

    public RefundPendingService(RefundPendingMapper refundPendingMapper, LessonMapper lessonMapper,
                                OperationLogger operationLogger, BillingSupport support) {
        this.refundPendingMapper = refundPendingMapper;
        this.lessonMapper = lessonMapper;
        this.operationLogger = operationLogger;
        this.support = support;
    }

    /** 待办列表（§11.1）：status 可选，待处理跨月仍返回（无月份过滤），id DESC。 */
    public PageResult<RefundPendingVO> page(Long teacherId, RefundPendingQuery q) {
        RefundPendingQuery query = q == null ? new RefundPendingQuery(null, null, 1, 20) : q;
        support.checkPage(query.page(), query.size());
        String status = null;
        if (query.status() != null && !query.status().isBlank()) {
            status = RefundPendingStatus.of(query.status().trim()).getCode();
        }
        LambdaQueryWrapper<RefundPending> wrapper = new LambdaQueryWrapper<RefundPending>()
                .eq(RefundPending::getTeacherId, teacherId)
                .eq(status != null, RefundPending::getStatus, status)
                .eq(query.studentId() != null, RefundPending::getStudentId, query.studentId())
                .orderByDesc(RefundPending::getId);
        IPage<RefundPending> page = refundPendingMapper.selectPage(new Page<>(query.page(), query.size()), wrapper);
        return new PageResult<>(page.getRecords().stream().map(this::toVO).toList(),
                page.getTotal(), query.page(), query.size());
    }

    /** 标记已转账（§11.2）：仅 PENDING，写入服务端处理时间与操作记录。 */
    @Transactional(rollbackFor = Exception.class)
    public RefundPendingVO transfer(Long teacherId, SourceClient source, Long id,
                                    RefundPendingTransferRequest req) {
        RefundPending pending = assertOwned(teacherId, id);
        if (!RefundPendingStatus.PENDING.getCode().equals(pending.getStatus())) {
            throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "仅待处理未挂账退款可标记已转账");
        }
        LocalDateTime processedAt = DateTimeUtil.now();
        OpMeta meta = req == null ? RefundPendingTransferRequest.empty().toMeta() : req.toMeta();
        refundPendingMapper.update(null, new LambdaUpdateWrapper<RefundPending>()
                .eq(RefundPending::getId, id)
                .set(RefundPending::getStatus, RefundPendingStatus.PROCESSED.getCode())
                .set(RefundPending::getProcessedAt, processedAt)
                .set(RefundPending::getRemark, meta.remark()));
        operationLogger.write(new OperationWriteCommand(
                teacherId, pending.getStudentId(), OperationObjectType.REFUND_PENDING, id,
                OperationAction.REFUND_PENDING_PROCESS,
                RefundPendingStatus.PENDING.getCode(), RefundPendingStatus.PROCESSED.getCode(),
                meta.remark(),
                support.toJson(BillingSupport.extra("processedAt", processedAt.format(JacksonConfig.DATE_TIME_FORMATTER))),
                meta.attachmentIds(), source));
        return toVO(refundPendingMapper.selectById(id));
    }

    /**
     * 月初结算将一笔仍 PENDING 的折价转未挂账退款（backend-design §3.7 / §5.2）。
     * 条件更新 + 唯一键双保险：折价已被账单消费/已转过/已存在记录时返回 empty。
     */
    @Transactional(rollbackFor = Exception.class)
    public Optional<RefundPending> createForLesson(Lesson lesson, SourceClient source, String remark) {
        int affected = lessonMapper.update(null, new LambdaUpdateWrapper<Lesson>()
                .eq(Lesson::getId, lesson.getId())
                .eq(Lesson::getDeductionState, DeductionState.PENDING.getCode())
                .gt(Lesson::getDeductionAmount, 0)
                .set(Lesson::getDeductionState, DeductionState.UNBILLED_REFUND.getCode()));
        if (affected != 1) {
            return Optional.empty();
        }
        RefundPending pending = new RefundPending();
        pending.setTeacherId(lesson.getTeacherId());
        pending.setStudentId(lesson.getStudentId());
        pending.setSourceLessonId(lesson.getId());
        pending.setSourceMonth(lesson.getBelongMonth());
        pending.setAmount(lesson.getDeductionAmount());
        pending.setStatus(RefundPendingStatus.PENDING.getCode());
        pending.setProcessedAt(null);
        pending.setRemark("");
        try {
            refundPendingMapper.insert(pending);
        } catch (DuplicateKeyException ex) {
            return Optional.empty();
        }
        String logRemark = remark == null || remark.isBlank()
                ? "少上折价转未挂账退款（来源月份 " + lesson.getBelongMonth() + "）"
                : remark;
        operationLogger.write(new OperationWriteCommand(
                lesson.getTeacherId(), lesson.getStudentId(), OperationObjectType.REFUND_PENDING, pending.getId(),
                OperationAction.REFUND_PENDING_GENERATE, null, RefundPendingStatus.PENDING.getCode(),
                logRemark, null, List.of(), source));
        return Optional.of(pending);
    }

    /** 归属校验：不存在或跨教师统一 40401。 */
    public RefundPending assertOwned(Long teacherId, Long id) {
        RefundPending pending = refundPendingMapper.selectOne(new LambdaQueryWrapper<RefundPending>()
                .eq(RefundPending::getId, id)
                .eq(RefundPending::getTeacherId, teacherId)
                .last("LIMIT 1"));
        if (pending == null) {
            throw BizException.notFound("未挂账退款");
        }
        return pending;
    }

    private RefundPendingVO toVO(RefundPending pending) {
        Lesson lesson = lessonMapper.selectById(pending.getSourceLessonId());
        Long subjectId = lesson == null ? null : support.subjectIdOfCourse(lesson.getCourseId());
        return new RefundPendingVO(
                pending.getId(), pending.getStudentId(), support.studentName(pending.getStudentId()),
                pending.getSourceLessonId(), pending.getSourceMonth(),
                lesson == null ? null : lesson.getLessonDate(),
                subjectId, support.subjectName(subjectId),
                lesson == null ? null : lesson.getShortMinutes(),
                lesson == null ? null : lesson.getPlannedMinutes(),
                pending.getAmount(), pending.getStatus(), RefundPendingStatus.labelOf(pending.getStatus()),
                pending.getProcessedAt(), pending.getRemark(), pending.getCreatedAt());
    }
}
