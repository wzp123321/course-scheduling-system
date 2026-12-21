package com.css.billing.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.css.billing.dto.RefundMarkRequest;
import com.css.billing.dto.RefundQuery;
import com.css.billing.entity.Bill;
import com.css.billing.entity.Refund;
import com.css.billing.entity.RefundItem;
import com.css.billing.mapper.BillMapper;
import com.css.billing.mapper.RefundItemMapper;
import com.css.billing.mapper.RefundMapper;
import com.css.billing.vo.RefundDetailVO;
import com.css.billing.vo.RefundItemVO;
import com.css.billing.vo.RefundListItemVO;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.RefundStatus;
import com.css.common.enums.SourceClient;
import com.css.common.log.OperationLogService;
import com.css.common.log.OperationLogger;
import com.css.common.log.dto.OpMeta;
import com.css.common.log.dto.OperationWriteCommand;
import com.css.common.log.vo.OperationLogVO;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.common.web.PageResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 退费单查询与到账流转（tasks 6.9 / api-contract.md §10 / backend-design §3.7）。
 * 生成入口 {@link #createRefund} 供退课结算（tasks 6.8）同事务调用。
 */
@Service
public class RefundService {

    private final RefundMapper refundMapper;
    private final RefundItemMapper refundItemMapper;
    private final BillMapper billMapper;
    private final OperationLogger operationLogger;
    private final OperationLogService operationLogService;
    private final BillingSupport support;

    public RefundService(RefundMapper refundMapper, RefundItemMapper refundItemMapper, BillMapper billMapper,
                         OperationLogger operationLogger, OperationLogService operationLogService,
                         BillingSupport support) {
        this.refundMapper = refundMapper;
        this.refundItemMapper = refundItemMapper;
        this.billMapper = billMapper;
        this.operationLogger = operationLogger;
        this.operationLogService = operationLogService;
        this.support = support;
    }

    /** 列表（§10.1）：状态/学生筛选，id DESC，分页。 */
    public PageResult<RefundListItemVO> page(Long teacherId, RefundQuery q) {
        RefundQuery query = q == null ? new RefundQuery(null, null, 1, 20) : q;
        support.checkPage(query.page(), query.size());
        String status = null;
        if (query.status() != null && !query.status().isBlank()) {
            status = RefundStatus.of(query.status().trim()).getCode();
        }
        LambdaQueryWrapper<Refund> wrapper = new LambdaQueryWrapper<Refund>()
                .eq(Refund::getTeacherId, teacherId)
                .eq(status != null, Refund::getStatus, status)
                .eq(query.studentId() != null, Refund::getStudentId, query.studentId())
                .orderByDesc(Refund::getId);
        IPage<Refund> page = refundMapper.selectPage(new Page<>(query.page(), query.size()), wrapper);
        return new PageResult<>(page.getRecords().stream().map(this::toListItem).toList(),
                page.getTotal(), query.page(), query.size());
    }

    /** 详情（§10.2）：列表项全部字段 + REFUND 对象维度操作记录（倒序）。 */
    public RefundDetailVO detail(Long teacherId, Long refundId) {
        Refund refund = assertOwned(teacherId, refundId);
        List<OperationLogVO> logs = operationLogService.listByObject(OperationObjectType.REFUND, refundId, teacherId);
        return RefundDetailVO.of(toListItem(refund), logs);
    }

    /** 标记已退（§10.3）：仅 PENDING_REFUND，实际到账日期不得晚于今天；原收费单金额不改。 */
    @Transactional(rollbackFor = Exception.class)
    public RefundDetailVO markRefunded(Long teacherId, SourceClient source, Long refundId, RefundMarkRequest req) {
        Refund refund = assertOwned(teacherId, refundId);
        if (!RefundStatus.PENDING_REFUND.getCode().equals(refund.getStatus())) {
            throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "仅待退退费单可标记已退");
        }
        RefundMarkRequest request = req == null ? new RefundMarkRequest(null, null, null) : req;
        LocalDate refundDate = request.refundDate();
        if (refundDate == null) {
            throw BizException.param("refundDate", "实际到账日期不能为空");
        }
        if (refundDate.isAfter(DateTimeUtil.today())) {
            throw BizException.param("refundDate", "实际到账日期不得晚于今天");
        }
        OpMeta meta = request.toMeta();
        String existingRemark = refund.getRemark() == null ? "" : refund.getRemark();
        String remark = meta.remark().isBlank() ? existingRemark
                : (existingRemark.isBlank() ? meta.remark() : existingRemark + "；" + meta.remark());
        refundMapper.update(null, new LambdaUpdateWrapper<Refund>()
                .eq(Refund::getId, refundId)
                .set(Refund::getStatus, RefundStatus.REFUNDED.getCode())
                .set(Refund::getRefundDate, refundDate)
                .set(Refund::getRemark, remark));
        operationLogger.write(new OperationWriteCommand(
                teacherId, refund.getStudentId(), OperationObjectType.REFUND, refundId,
                OperationAction.REFUND_MARK_REFUNDED,
                RefundStatus.PENDING_REFUND.getCode(), RefundStatus.REFUNDED.getCode(), meta.remark(),
                support.toJson(BillingSupport.extra("refundDate", refundDate.toString())),
                meta.attachmentIds(), source));
        return detail(teacherId, refundId);
    }

    /**
     * 退课时生成退费单（backend-design §3.7 / tasks 6.8 内部调用）：每原收费单最多一张（uk_refund_bill）。
     * 已存在时直接返回原单，保证重复调用幂等；日志备注默认与退费单备注相同。
     */
    @Transactional(rollbackFor = Exception.class)
    public Refund createRefund(Long teacherId, Long studentId, Bill bill, List<RefundItem> items,
                               String remark, SourceClient source) {
        return createRefund(teacherId, studentId, bill, items, remark, remark, source);
    }

    /**
     * 生成退费单并写 {@code REFUND_GENERATE} 日志：退费单备注与日志备注可分开传入（Q42）。
     * 日志备注为空时回退为退费单备注。
     */
    @Transactional(rollbackFor = Exception.class)
    public Refund createRefund(Long teacherId, Long studentId, Bill bill, List<RefundItem> items,
                               String remark, String logRemark, SourceClient source) {
        Refund existing = refundMapper.selectOne(new LambdaQueryWrapper<Refund>()
                .eq(Refund::getBillId, bill.getId())
                .last("LIMIT 1"));
        if (existing != null) {
            return existing;
        }
        List<RefundItem> rows = items == null ? List.of() : items;
        int total = rows.stream().mapToInt(i -> i.getSubtotal() == null ? 0 : i.getSubtotal()).sum();
        Refund refund = new Refund();
        refund.setTeacherId(teacherId);
        refund.setStudentId(studentId);
        refund.setBillId(bill.getId());
        refund.setTotalAmount(total);
        refund.setStatus(RefundStatus.PENDING_REFUND.getCode());
        refund.setRefundDate(null);
        refund.setRemark(remark == null ? "" : remark);
        refundMapper.insert(refund);
        for (RefundItem item : rows) {
            item.setId(null);
            item.setRefundId(refund.getId());
            refundItemMapper.insert(item);
        }
        String logText = logRemark == null || logRemark.isBlank() ? refund.getRemark() : logRemark;
        operationLogger.write(new OperationWriteCommand(
                teacherId, studentId, OperationObjectType.REFUND, refund.getId(),
                OperationAction.REFUND_GENERATE, null, RefundStatus.PENDING_REFUND.getCode(),
                logText, null, List.of(), source));
        return refund;
    }

    /** 归属校验：不存在或跨教师统一 40401。 */
    public Refund assertOwned(Long teacherId, Long refundId) {
        Refund refund = refundMapper.selectOne(new LambdaQueryWrapper<Refund>()
                .eq(Refund::getId, refundId)
                .eq(Refund::getTeacherId, teacherId)
                .last("LIMIT 1"));
        if (refund == null) {
            throw BizException.notFound("退费单");
        }
        return refund;
    }

    private RefundListItemVO toListItem(Refund refund) {
        Bill bill = billMapper.selectById(refund.getBillId());
        List<RefundItem> items = refundItemMapper.selectList(new LambdaQueryWrapper<RefundItem>()
                .eq(RefundItem::getRefundId, refund.getId())
                .orderByAsc(RefundItem::getId));
        List<RefundItemVO> itemVOs = new ArrayList<>(items.size());
        for (RefundItem item : items) {
            itemVOs.add(new RefundItemVO(item.getId(), item.getSubjectId(), support.subjectName(item.getSubjectId()),
                    item.getLessonCount(), item.getUnitPrice(), item.getSubtotal()));
        }
        return new RefundListItemVO(refund.getId(), refund.getStudentId(), support.studentName(refund.getStudentId()),
                refund.getBillId(), bill == null ? null : bill.getMonth(), refund.getTotalAmount(),
                refund.getStatus(), RefundStatus.labelOf(refund.getStatus()), refund.getRefundDate(),
                refund.getRemark(), itemVOs, refund.getCreatedAt(), refund.getUpdatedAt());
    }
}
