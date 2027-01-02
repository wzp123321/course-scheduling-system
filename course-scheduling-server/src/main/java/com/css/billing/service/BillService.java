package com.css.billing.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.css.billing.dto.BillMarkPaidRequest;
import com.css.billing.dto.BillQuery;
import com.css.billing.dto.BillRevokeRequest;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillDeduction;
import com.css.billing.entity.BillItem;
import com.css.billing.mapper.BillDeductionMapper;
import com.css.billing.mapper.BillItemMapper;
import com.css.billing.mapper.BillMapper;
import com.css.billing.vo.BillDeductionVO;
import com.css.billing.vo.BillDetailVO;
import com.css.billing.vo.BillItemVO;
import com.css.billing.vo.BillListItemVO;
import com.css.billing.vo.BillPaidMonthVO;
import com.css.common.enums.BillItemType;
import com.css.common.enums.BillStatus;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.log.OperationLogService;
import com.css.common.log.OperationLogger;
import com.css.common.log.dto.OpMeta;
import com.css.common.log.dto.OperationWriteCommand;
import com.css.common.log.vo.OperationLogVO;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.common.web.PageResult;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.student.mapper.StudentMapper;
import com.css.student.mapper.StudentQueryMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * 收费单查询与收款状态流转（tasks 6.5 / api-contract.md §9 / backend-design §3.7）。
 */
@Service
public class BillService {

    private final BillMapper billMapper;
    private final BillItemMapper billItemMapper;
    private final BillDeductionMapper billDeductionMapper;
    private final LessonMapper lessonMapper;
    private final StudentMapper studentMapper;
    private final StudentQueryMapper studentQueryMapper;
    private final OperationLogger operationLogger;
    private final OperationLogService operationLogService;
    private final BillingSupport support;
    private final TeacherWriteLock teacherWriteLock;

    public BillService(BillMapper billMapper, BillItemMapper billItemMapper,
                       BillDeductionMapper billDeductionMapper, LessonMapper lessonMapper,
                       StudentMapper studentMapper, StudentQueryMapper studentQueryMapper,
                       OperationLogger operationLogger,
                       OperationLogService operationLogService, BillingSupport support,
                       TeacherWriteLock teacherWriteLock) {
        this.billMapper = billMapper;
        this.billItemMapper = billItemMapper;
        this.billDeductionMapper = billDeductionMapper;
        this.lessonMapper = lessonMapper;
        this.studentMapper = studentMapper;
        this.studentQueryMapper = studentQueryMapper;
        this.operationLogger = operationLogger;
        this.operationLogService = operationLogService;
        this.support = support;
        this.teacherWriteLock = teacherWriteLock;
    }

    /** 转义 LIKE 通配符，避免 % / _ 放大扫描范围。 */
    private static String escapeLike(String keyword) {
        return keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** 列表（§9.1）：月份/学生/状态/姓名模糊筛选，month DESC, id DESC，分页。 */
    public PageResult<BillListItemVO> page(Long teacherId, BillQuery q) {
        BillQuery query = q == null ? new BillQuery(null, null, null, null, 1, 20) : q;
        support.checkPage(query.page(), query.size());
        String month = null;
        if (query.month() != null && !query.month().isBlank()) {
            month = MonthUtil.format(MonthUtil.parseMonth(query.month().trim()));
        }
        String status = null;
        if (query.status() != null && !query.status().isBlank()) {
            status = BillStatus.of(query.status().trim()).getCode();
        }
        List<Long> studentIds = null;
        if (query.keyword() != null && !query.keyword().isBlank()) {
            String keyword = query.keyword().trim();
            if (keyword.length() > 20) {
                throw BizException.param("keyword", "搜索关键字不能超过 20 个字符");
            }
            studentIds = studentQueryMapper.selectIdsByTeacherAndName(teacherId, escapeLike(keyword));
            if (studentIds.isEmpty()) {
                return PageResult.empty(query.page(), query.size());
            }
        }

        LambdaQueryWrapper<Bill> wrapper = new LambdaQueryWrapper<Bill>()
                .eq(Bill::getTeacherId, teacherId)
                .eq(month != null, Bill::getMonth, month)
                .eq(query.studentId() != null, Bill::getStudentId, query.studentId())
                .eq(status != null, Bill::getStatus, status)
                .in(studentIds != null, Bill::getStudentId, studentIds)
                .orderByDesc(Bill::getMonth)
                .orderByDesc(Bill::getId);
        IPage<Bill> page = billMapper.selectPage(new Page<>(query.page(), query.size()), wrapper);
        List<BillListItemVO> list = page.getRecords().stream().map(this::toListItem).toList();
        return new PageResult<>(list, page.getTotal(), query.page(), query.size());
    }

    /**
     * 收款月已收列表（GET /api/bills/paid-month）：仅当前教师、status=PAID、paid_date 在所选自然月，
     * 按收款日期 ASC、id ASC；totalAmount 为全部匹配行合计，不受分页影响。
     * month 为空取服务端当月；page/size 沿用 BillingSupport.checkPage（非法 40001）。
     */
    public BillPaidMonthVO paidMonth(Long teacherId, YearMonth month, int page, int size) {
        support.checkPage(page, size);
        YearMonth targetMonth = month == null ? DateTimeUtil.currentMonth() : month;
        LocalDate start = targetMonth.atDay(1);
        LocalDate end = targetMonth.atEndOfMonth();
        String paidStatus = BillStatus.PAID.getCode();

        LambdaQueryWrapper<Bill> wrapper = new LambdaQueryWrapper<Bill>()
                .eq(Bill::getTeacherId, teacherId)
                .eq(Bill::getStatus, paidStatus)
                .ge(Bill::getPaidDate, start)
                .le(Bill::getPaidDate, end)
                .orderByAsc(Bill::getPaidDate)
                .orderByAsc(Bill::getId);
        IPage<Bill> pageResult = billMapper.selectPage(new Page<>(page, size), wrapper);
        List<BillListItemVO> bills = pageResult.getRecords().stream().map(this::toListItem).toList();
        long totalAmount = billMapper.sumPaidAmount(teacherId, paidStatus, start, end);
        return new BillPaidMonthVO(MonthUtil.format(targetMonth), pageResult.getTotal(),
                totalAmount, page, size, bills);
    }

    /** 详情（§9.2）：列表项全部字段 + BILL 对象维度操作记录（倒序）。 */
    public BillDetailVO detail(Long teacherId, Long billId) {
        Bill bill = assertOwned(teacherId, billId);
        List<OperationLogVO> logs = operationLogService.listByObject(OperationObjectType.BILL, billId, teacherId);
        return BillDetailVO.of(toListItem(bill), logs);
    }

    /** 标记已收（§9.3）：仅 UNPAID，收款日期不得晚于今天。 */
    @Transactional(rollbackFor = Exception.class)
    public BillDetailVO markPaid(Long teacherId, SourceClient source, Long billId, BillMarkPaidRequest req) {
        teacherWriteLock.lock(teacherId);
        Bill bill = assertOwned(teacherId, billId);
        if (!BillStatus.UNPAID.getCode().equals(bill.getStatus())) {
            throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "仅未收收费单可标记已收");
        }
        BillMarkPaidRequest request = req == null ? new BillMarkPaidRequest(null, null, null) : req;
        LocalDate paidDate = request.paidDate();
        if (paidDate == null) {
            throw BizException.param("paidDate", "收款日期不能为空");
        }
        if (paidDate.isAfter(DateTimeUtil.today())) {
            throw BizException.param("paidDate", "收款日期不得晚于今天");
        }
        OpMeta meta = request.toMeta();
        int rows = billMapper.update(null, new LambdaUpdateWrapper<Bill>()
                .eq(Bill::getId, billId)
                .eq(Bill::getTeacherId, teacherId)
                .eq(Bill::getStatus, BillStatus.UNPAID.getCode())
                .set(Bill::getStatus, BillStatus.PAID.getCode())
                .set(Bill::getPaidDate, paidDate)
                .set(Bill::getRemark, meta.remark()));
        if (rows != 1) {
            throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "仅未收收费单可标记已收");
        }
        operationLogger.write(new OperationWriteCommand(
                teacherId, bill.getStudentId(), OperationObjectType.BILL, billId, OperationAction.BILL_MARK_PAID,
                BillStatus.UNPAID.getCode(), BillStatus.PAID.getCode(), meta.remark(),
                support.toJson(BillingSupport.extra("paidDate", paidDate.toString())),
                meta.attachmentIds(), source));
        return detail(teacherId, billId);
    }

    /** 撤销收款（§9.4）：仅 PAID，清空 paid_date，明细/金额/课次归属不变。 */
    @Transactional(rollbackFor = Exception.class)
    public BillDetailVO revokePaid(Long teacherId, SourceClient source, Long billId, BillRevokeRequest req) {
        teacherWriteLock.lock(teacherId);
        Bill bill = assertOwned(teacherId, billId);
        if (!BillStatus.PAID.getCode().equals(bill.getStatus())) {
            throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "仅已收收费单可撤销收款");
        }
        LocalDate originalPaidDate = bill.getPaidDate();
        OpMeta meta = req == null ? BillRevokeRequest.empty().toMeta() : req.toMeta();
        int rows = billMapper.update(null, new LambdaUpdateWrapper<Bill>()
                .eq(Bill::getId, billId)
                .eq(Bill::getTeacherId, teacherId)
                .eq(Bill::getStatus, BillStatus.PAID.getCode())
                .set(Bill::getStatus, BillStatus.UNPAID.getCode())
                .set(Bill::getPaidDate, null)
                .set(Bill::getRemark, meta.remark()));
        if (rows != 1) {
            throw BizException.of(ErrorCode.DOC_STATUS_NOT_ALLOWED, "仅已收收费单可撤销收款");
        }
        operationLogger.write(new OperationWriteCommand(
                teacherId, bill.getStudentId(), OperationObjectType.BILL, billId, OperationAction.BILL_REVOKE_PAID,
                BillStatus.PAID.getCode(), BillStatus.UNPAID.getCode(), meta.remark(),
                support.toJson(BillingSupport.extra("originalPaidDate",
                        originalPaidDate == null ? null : originalPaidDate.toString())),
                meta.attachmentIds(), source));
        return detail(teacherId, billId);
    }

    /** 归属校验：不存在或跨教师统一 40401。 */
    public Bill assertOwned(Long teacherId, Long billId) {
        Bill bill = billMapper.selectOne(new LambdaQueryWrapper<Bill>()
                .eq(Bill::getId, billId)
                .eq(Bill::getTeacherId, teacherId)
                .last("LIMIT 1"));
        if (bill == null) {
            throw BizException.notFound("收费单");
        }
        return bill;
    }

    // ------------------------------------------------------------------ 装配

    private BillListItemVO toListItem(Bill bill) {
        List<BillItem> items = billItemMapper.selectList(new LambdaQueryWrapper<BillItem>()
                .eq(BillItem::getBillId, bill.getId())
                .orderByAsc(BillItem::getId));
        List<BillDeduction> deductions = billDeductionMapper.selectList(new LambdaQueryWrapper<BillDeduction>()
                .eq(BillDeduction::getBillId, bill.getId())
                .orderByAsc(BillDeduction::getId));
        List<BillItemVO> itemVOs = new ArrayList<>(items.size());
        for (BillItem item : items) {
            itemVOs.add(new BillItemVO(item.getId(), item.getSubjectId(), support.subjectName(item.getSubjectId()),
                    item.getItemType(), BillItemType.labelOf(item.getItemType()), item.getSourceMonth(),
                    item.getLessonCount(), item.getUnitPrice(), item.getSubtotal()));
        }
        List<BillDeductionVO> deductionVOs = new ArrayList<>(deductions.size());
        int deductionTotal = 0;
        for (BillDeduction deduction : deductions) {
            deductionTotal += deduction.getDeductionAmount() == null ? 0 : deduction.getDeductionAmount();
            Lesson sourceLesson = deduction.getLessonId() == null ? null : lessonMapper.selectById(deduction.getLessonId());
            deductionVOs.add(new BillDeductionVO(deduction.getId(), deduction.getLessonId(),
                    deduction.getSubjectId(), support.subjectName(deduction.getSubjectId()),
                    deduction.getSourceMonth(), sourceLesson == null ? null : sourceLesson.getLessonDate(),
                    deduction.getShortMinutes(), deduction.getPlannedMinutes(), deduction.getDeductionAmount()));
        }
        return new BillListItemVO(bill.getId(), bill.getMonth(), bill.getStudentId(),
                support.studentName(bill.getStudentId()), bill.getTotalAmount(),
                bill.getStatus(), BillStatus.labelOf(bill.getStatus()), bill.getPaidDate(), bill.getRemark(),
                itemVOs, deductionTotal, deductionVOs, bill.getCreatedAt(), bill.getUpdatedAt());
    }
}
