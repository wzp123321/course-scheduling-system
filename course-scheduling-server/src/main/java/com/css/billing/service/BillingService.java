package com.css.billing.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillDeduction;
import com.css.billing.entity.BillItem;
import com.css.billing.mapper.BillDeductionMapper;
import com.css.billing.mapper.BillItemMapper;
import com.css.billing.mapper.BillMapper;
import com.css.billing.vo.BillGenerateEntryVO;
import com.css.billing.vo.BillGenerateResultVO;
import com.css.common.enums.BillGenerateAction;
import com.css.common.enums.BillItemType;
import com.css.common.enums.BillStatus;
import com.css.common.enums.DeductionState;
import com.css.common.enums.LessonStatus;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.log.OperationLogger;
import com.css.common.log.dto.OperationWriteCommand;
import com.css.common.log.dto.OpMeta;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.security.SourceClientContext;
import com.css.common.util.MonthUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.service.LessonQuery;
import com.css.lesson.service.LessonStateService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 月度计费（tasks 6.4 / backend-design §5.1，D7 完整分支）。
 * <p>不暴露 HTTP，由排课保存事务与月初任务间接调用；学费单价快照与折价单价分别取
 * {@code student_price} 与 {@link LessonStateService#resolveDeductionUnitPrice}（后者在部分上课时已固化到 lesson）。</p>
 */
@Service
public class BillingService {

    private final BillMapper billMapper;
    private final BillItemMapper billItemMapper;
    private final BillDeductionMapper billDeductionMapper;
    private final LessonMapper lessonMapper;
    private final OperationLogger operationLogger;
    private final BillingSupport support;
    private final TeacherWriteLock teacherWriteLock;

    public BillingService(BillMapper billMapper, BillItemMapper billItemMapper,
                          BillDeductionMapper billDeductionMapper, LessonMapper lessonMapper,
                          OperationLogger operationLogger, BillingSupport support,
                          TeacherWriteLock teacherWriteLock) {
        this.billMapper = billMapper;
        this.billItemMapper = billItemMapper;
        this.billDeductionMapper = billDeductionMapper;
        this.lessonMapper = lessonMapper;
        this.operationLogger = operationLogger;
        this.support = support;
        this.teacherWriteLock = teacherWriteLock;
    }

    /**
     * 为某教师某月生成/重算收费单（backend-design §5.1 步骤 1–4）。
     *
     * @param teacherId 当前教师（JWT）
     * @param month     收费月份
     * @return 受影响学生的出账条目（CREATED / UPDATED / REVIVED / SKIPPED_PAID）
     */
    @Transactional(rollbackFor = Exception.class)
    public BillGenerateResultVO generateForMonth(Long teacherId, YearMonth month) {
        if (teacherId == null || month == null) {
            throw BizException.param("month", "教师与月份不能为空");
        }
        // 统一锁序第一把锁：teacher 行；被 ScheduleService.save 调用时在同一事务内重入。
        teacherWriteLock.lock(teacherId);
        SourceClient src = SourceClientContext.current();
        String monthStr = MonthUtil.format(month);

        // 步骤 1：当月未计费活课次（复用 LessonQuery.LIVE 口径）
        List<Lesson> currentUnbilled = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .isNull(Lesson::getBillId)
                .eq(Lesson::getBelongMonth, monthStr)
                .in(Lesson::getStatus, LessonQuery.LIVE)
                .orderByAsc(Lesson::getId));
        if (currentUnbilled.isEmpty()) {
            return BillGenerateResultVO.empty();
        }

        // 步骤 2–3：逐学生处理（学生 ID 升序）
        List<Long> studentIds = currentUnbilled.stream()
                .map(Lesson::getStudentId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toCollection(TreeSet::new)).stream().toList();
        Map<Long, Long> subjectCache = new LinkedHashMap<>();
        List<BillGenerateEntryVO> entries = new ArrayList<>();
        for (Long studentId : studentIds) {
            List<Lesson> current = currentUnbilled.stream()
                    .filter(l -> studentId.equals(l.getStudentId()))
                    .toList();
            Bill existingBill = billMapper.selectOne(new LambdaQueryWrapper<Bill>()
                    .eq(Bill::getTeacherId, teacherId)
                    .eq(Bill::getStudentId, studentId)
                    .eq(Bill::getMonth, monthStr)
                    .last("LIMIT 1 FOR UPDATE"));

            // 分支 C：已收跳过（不修改任何数据，新加课次留待下张账单往月补计）
            if (existingBill != null && BillStatus.PAID.getCode().equals(existingBill.getStatus())) {
                entries.add(BillGenerateEntryVO.of(existingBill.getId(), studentId,
                        support.studentName(studentId), monthStr, BillGenerateAction.SKIPPED_PAID,
                        existingBill.getTotalAmount(), BillStatus.PAID.getCode()));
                continue;
            }

            if (existingBill != null && BillStatus.CANCELLED.getCode().equals(existingBill.getStatus())) {
                // 分支 D：复活已取消账单（Q19 默认口径）
                reviveBill(existingBill, teacherId, studentId, monthStr, current, src, subjectCache, entries);
            } else if (existingBill != null) {
                // 分支 B：并入未收账单重算
                mergeBill(existingBill, teacherId, studentId, monthStr, current, src, subjectCache, entries);
            } else {
                // 分支 A：新建账单
                createBill(teacherId, studentId, monthStr, current, src, subjectCache, entries);
            }
        }
        return new BillGenerateResultVO(entries);
    }

    // ------------------------------------------------------------------ 分支 A：新建

    private void createBill(Long teacherId, Long studentId, String monthStr, List<Lesson> current,
                            SourceClient src, Map<Long, Long> subjectCache, List<BillGenerateEntryVO> entries) {
        Bill bill = new Bill();
        bill.setTeacherId(teacherId);
        bill.setStudentId(studentId);
        bill.setMonth(monthStr);
        bill.setTotalAmount(0);
        bill.setStatus(BillStatus.UNPAID.getCode());
        bill.setPaidDate(null);
        bill.setRemark("");
        try {
            billMapper.insert(bill);
        } catch (DuplicateKeyException ex) {
            // 唯一键 (student_id, month) 兜底：并发出账时当前事务重查最新账单并按状态重算，绝不重复插入。
            Bill existing = billMapper.selectByStudentMonthForUpdate(studentId, monthStr);
            if (existing == null) {
                throw ex;
            }
            if (BillStatus.PAID.getCode().equals(existing.getStatus())) {
                entries.add(BillGenerateEntryVO.of(existing.getId(), studentId, support.studentName(studentId),
                        monthStr, BillGenerateAction.SKIPPED_PAID, existing.getTotalAmount(),
                        BillStatus.PAID.getCode()));
            } else if (BillStatus.CANCELLED.getCode().equals(existing.getStatus())) {
                reviveBill(existing, teacherId, studentId, monthStr, current, src, subjectCache, entries);
            } else {
                mergeBill(existing, teacherId, studentId, monthStr, current, src, subjectCache, entries);
            }
            return;
        }
        Long billId = bill.getId();

        List<Lesson> prior = priorLessons(teacherId, studentId, monthStr);
        int normalLessons = applyNormalLines(billId, studentId, monthStr, current, false, subjectCache);
        int priorLessons = applyPriorLines(billId, studentId, prior, false, subjectCache);
        DeductionSummary deduction = consumeDeductions(billId, teacherId, studentId, monthStr, src, subjectCache);
        int deductionAmount = deduction.amount();
        int total = recalcBillTotal(billId);
        writeBackBill(billId, concat(current, prior));

        String remark = "生成 " + monthStr + " 收费单：当月 " + normalLessons + " 节，往月补计 "
                + priorLessons + " 节，折价扣减 " + deductionAmount + " 分";
        writeLog(bill, studentId, OperationAction.BILL_GENERATE, null, BillStatus.UNPAID.getCode(),
                remark, BillingSupport.extra("totalAmount", total, "normalLessons", normalLessons,
                        "priorLessons", priorLessons, "deductionAmount", deductionAmount), src);
        entries.add(BillGenerateEntryVO.of(billId, studentId, support.studentName(studentId), monthStr,
                BillGenerateAction.CREATED, total, BillStatus.UNPAID.getCode()));
    }

    // ------------------------------------------------------------------ 分支 B：未收并入重算

    private void mergeBill(Bill bill, Long teacherId, Long studentId, String monthStr, List<Lesson> current,
                           SourceClient src, Map<Long, Long> subjectCache, List<BillGenerateEntryVO> entries) {
        int oldTotal = bill.getTotalAmount() == null ? 0 : bill.getTotalAmount();
        Long billId = bill.getId();

        List<Lesson> prior = priorLessons(teacherId, studentId, monthStr);
        int normalLessons = applyNormalLines(billId, studentId, monthStr, current, true, subjectCache);
        int priorLessons = applyPriorLines(billId, studentId, prior, true, subjectCache);
        DeductionSummary deduction = consumeDeductions(billId, teacherId, studentId, monthStr, src, subjectCache);
        int deductionAmount = deduction.amount();
        int newTotal = recalcBillTotal(billId);
        writeBackBill(billId, concat(current, prior));

        String remark = "并入新排课次 " + normalLessons + " 节、往月补计 " + priorLessons + " 节、折价 "
                + deduction.count() + " 笔，总额 " + oldTotal + " → " + newTotal;
        writeLog(bill, studentId, OperationAction.BILL_RECALCULATE,
                BillStatus.UNPAID.getCode(), BillStatus.UNPAID.getCode(), remark,
                BillingSupport.extra("oldTotalAmount", oldTotal, "newTotalAmount", newTotal,
                        "normalLessons", normalLessons, "priorLessons", priorLessons,
                        "deductionAmount", deductionAmount), src);
        entries.add(BillGenerateEntryVO.of(billId, studentId, support.studentName(studentId), monthStr,
                BillGenerateAction.UPDATED, newTotal, BillStatus.UNPAID.getCode()));
    }

    // ------------------------------------------------------------------ 分支 D：复活重算

    private void reviveBill(Bill bill, Long teacherId, Long studentId, String monthStr, List<Lesson> current,
                            SourceClient src, Map<Long, Long> subjectCache, List<BillGenerateEntryVO> entries) {
        Long billId = bill.getId();
        billItemMapper.delete(new LambdaQueryWrapper<BillItem>().eq(BillItem::getBillId, billId));
        billDeductionMapper.delete(new LambdaQueryWrapper<BillDeduction>().eq(BillDeduction::getBillId, billId));

        LambdaUpdateWrapper<Bill> uw = new LambdaUpdateWrapper<Bill>()
                .eq(Bill::getId, billId)
                .eq(Bill::getTeacherId, bill.getTeacherId())
                .eq(Bill::getStatus, BillStatus.CANCELLED.getCode())
                .set(Bill::getStatus, BillStatus.UNPAID.getCode())
                .set(Bill::getPaidDate, null)
                .set(Bill::getRemark, "");
        int revivedRows = billMapper.update(null, uw);
        if (revivedRows != 1) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "收费单状态已变化，请刷新后重试");
        }
        bill.setStatus(BillStatus.UNPAID.getCode());
        bill.setPaidDate(null);
        bill.setRemark("");

        List<Lesson> prior = priorLessons(teacherId, studentId, monthStr);
        applyNormalLines(billId, studentId, monthStr, current, false, subjectCache);
        applyPriorLines(billId, studentId, prior, false, subjectCache);
        DeductionSummary deduction = consumeDeductions(billId, teacherId, studentId, monthStr, src, subjectCache);
        int deductionAmount = deduction.amount();
        int total = recalcBillTotal(billId);
        writeBackBill(billId, concat(current, prior));

        writeLog(bill, studentId, OperationAction.BILL_REVIVE,
                BillStatus.CANCELLED.getCode(), BillStatus.UNPAID.getCode(),
                "复活已取消账单并重建明细，总额 " + total,
                BillingSupport.extra("totalAmount", total, "deductionAmount", deductionAmount), src);
        entries.add(BillGenerateEntryVO.of(billId, studentId, support.studentName(studentId), monthStr,
                BillGenerateAction.REVIVED, total, BillStatus.UNPAID.getCode()));
    }

    // ------------------------------------------------------------------ 明细与扣减

    /** 当月 NORMAL 明细行；merge=true 时已有行沿用行内单价快照累加。返回本次纳入的课次数。 */
    private int applyNormalLines(Long billId, Long studentId, String monthStr, List<Lesson> current,
                                 boolean merge, Map<Long, Long> subjectCache) {
        if (current.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (Map.Entry<Long, List<Lesson>> group : groupBySubject(current, subjectCache).entrySet()) {
            Long subjectId = group.getKey();
            int n = group.getValue().size();
            count += n;
            BillItem existing = findItem(billId, subjectId, BillItemType.NORMAL.getCode(), monthStr);
            if (merge && existing != null) {
                int lessonCount = (existing.getLessonCount() == null ? 0 : existing.getLessonCount()) + n;
                int unitPrice = existing.getUnitPrice() == null ? 0 : existing.getUnitPrice();
                existing.setLessonCount(lessonCount);
                existing.setSubtotal(lessonCount * unitPrice);
                int rows = billItemMapper.updateById(existing);
                if (rows != 1) {
                    throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "收费单明细已变化，请刷新后重试");
                }
            } else {
                insertItem(billId, studentId, subjectId, BillItemType.NORMAL.getCode(), monthStr, n,
                        support.currentPrice(studentId, subjectId));
            }
        }
        return count;
    }

    /** 往月补计 PRIOR_MONTH 明细行，按 (学科, 来源月份) 分组；merge=true 时已有行沿用快照累加。返回课次数。 */
    private int applyPriorLines(Long billId, Long studentId, List<Lesson> prior,
                                boolean merge, Map<Long, Long> subjectCache) {
        if (prior.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (Lesson lesson : prior) {
            count++;
        }
        // 按 (subjectId, sourceMonth) 聚合
        Map<String, List<Lesson>> grouped = new LinkedHashMap<>();
        for (Lesson lesson : prior) {
            Long subjectId = subjectOf(lesson, subjectCache);
            String key = subjectId + "|" + lesson.getBelongMonth();
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(lesson);
        }
        for (Map.Entry<String, List<Lesson>> group : grouped.entrySet()) {
            List<Lesson> rows = group.getValue();
            Long subjectId = subjectOf(rows.get(0), subjectCache);
            String sourceMonth = rows.get(0).getBelongMonth();
            int n = rows.size();
            BillItem existing = findItem(billId, subjectId, BillItemType.PRIOR_MONTH.getCode(), sourceMonth);
            if (merge && existing != null) {
                int lessonCount = (existing.getLessonCount() == null ? 0 : existing.getLessonCount()) + n;
                int unitPrice = existing.getUnitPrice() == null ? 0 : existing.getUnitPrice();
                existing.setLessonCount(lessonCount);
                existing.setSubtotal(lessonCount * unitPrice);
                int itemRows = billItemMapper.updateById(existing);
                if (itemRows != 1) {
                    throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "收费单明细已变化，请刷新后重试");
                }
            } else {
                insertItem(billId, studentId, subjectId, BillItemType.PRIOR_MONTH.getCode(), sourceMonth, n,
                        support.currentPrice(studentId, subjectId));
            }
        }
        return count;
    }

    private void insertItem(Long billId, Long studentId, Long subjectId, String itemType,
                            String sourceMonth, int lessonCount, int unitPrice) {
        BillItem item = new BillItem();
        item.setBillId(billId);
        item.setSubjectId(subjectId);
        item.setItemType(itemType);
        item.setSourceMonth(sourceMonth);
        item.setLessonCount(lessonCount);
        item.setUnitPrice(unitPrice);
        item.setSubtotal(lessonCount * unitPrice);
        billItemMapper.insert(item);
    }

    private BillItem findItem(Long billId, Long subjectId, String itemType, String sourceMonth) {
        return billItemMapper.selectOne(new LambdaQueryWrapper<BillItem>()
                .eq(BillItem::getBillId, billId)
                .eq(BillItem::getSubjectId, subjectId)
                .eq(BillItem::getItemType, itemType)
                .eq(BillItem::getSourceMonth, sourceMonth)
                .last("LIMIT 1"));
    }

    /** 本次折价汇总：笔数与金额（分）。 */
    private record DeductionSummary(int count, int amount) {
    }

    /** 逐笔搬运上月 PENDING 折价（条件更新保证只入账一次）。 */
    private DeductionSummary consumeDeductions(Long billId, Long teacherId, Long studentId, String monthStr,
                                               SourceClient src, Map<Long, Long> subjectCache) {
        List<Lesson> deductions = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStudentId, studentId)
                .eq(Lesson::getDeductionState, DeductionState.PENDING.getCode())
                .gt(Lesson::getDeductionAmount, 0)
                .eq(Lesson::getStatus, LessonStatus.PARTIAL.getCode())
                .lt(Lesson::getBelongMonth, monthStr)
                .orderByAsc(Lesson::getId));
        int count = 0;
        int total = 0;
        for (Lesson lesson : deductions) {
            LambdaUpdateWrapper<Lesson> uw = new LambdaUpdateWrapper<Lesson>()
                    .eq(Lesson::getId, lesson.getId())
                    .eq(Lesson::getDeductionState, DeductionState.PENDING.getCode())
                    .set(Lesson::getDeductionState, DeductionState.BILLED.getCode());
            if (lessonMapper.update(null, uw) != 1) {
                continue;
            }
            BillDeduction deduction = new BillDeduction();
            deduction.setBillId(billId);
            deduction.setLessonId(lesson.getId());
            deduction.setStudentId(studentId);
            deduction.setSubjectId(subjectOf(lesson, subjectCache));
            deduction.setSourceMonth(lesson.getBelongMonth());
            deduction.setShortMinutes(lesson.getShortMinutes());
            deduction.setPlannedMinutes(lesson.getPlannedMinutes());
            deduction.setDeductionAmount(lesson.getDeductionAmount());
            billDeductionMapper.insert(deduction);
            count++;
            total += lesson.getDeductionAmount() == null ? 0 : lesson.getDeductionAmount();
        }
        return new DeductionSummary(count, total);
    }

    // ------------------------------------------------------------------ 总额与回写

    /** 总额 = max(0, Σ明细小计 − Σ折价扣减)，防御性不为负（§4.6）。 */
    private int recalcBillTotal(Long billId) {
        List<BillItem> items = billItemMapper.selectList(new LambdaQueryWrapper<BillItem>()
                .eq(BillItem::getBillId, billId));
        List<BillDeduction> deductions = billDeductionMapper.selectList(new LambdaQueryWrapper<BillDeduction>()
                .eq(BillDeduction::getBillId, billId));
        int itemTotal = items.stream().mapToInt(i -> i.getSubtotal() == null ? 0 : i.getSubtotal()).sum();
        int deductionTotal = deductions.stream()
                .mapToInt(d -> d.getDeductionAmount() == null ? 0 : d.getDeductionAmount()).sum();
        int total = Math.max(0, itemTotal - deductionTotal);
        int rows = billMapper.update(null, new LambdaUpdateWrapper<Bill>()
                .eq(Bill::getId, billId)
                .set(Bill::getTotalAmount, total));
        if (rows != 1) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "收费单已变化，请刷新后重试");
        }
        return total;
    }

    /** 回写计费归属：仅 bill_id IS NULL 的课次被本次账单纳入。 */
    private void writeBackBill(Long billId, List<Lesson> lessons) {
        for (Lesson lesson : lessons) {
            int rows = lessonMapper.update(null, new LambdaUpdateWrapper<Lesson>()
                    .eq(Lesson::getId, lesson.getId())
                    .isNull(Lesson::getBillId)
                    .set(Lesson::getBillId, billId));
            if (rows != 1) {
                throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "课次计费归属已变化，请刷新后重试");
            }
        }
    }

    // ------------------------------------------------------------------ 查询与工具

    private List<Lesson> priorLessons(Long teacherId, Long studentId, String monthStr) {
        return lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStudentId, studentId)
                .isNull(Lesson::getBillId)
                .lt(Lesson::getBelongMonth, monthStr)
                .in(Lesson::getStatus, LessonQuery.LIVE)
                .orderByAsc(Lesson::getId));
    }

    private Long subjectOf(Lesson lesson, Map<Long, Long> subjectCache) {
        Long courseId = lesson.getCourseId();
        if (subjectCache.containsKey(courseId)) {
            return subjectCache.get(courseId);
        }
        Long subjectId = support.subjectIdOfCourse(courseId);
        if (subjectId == null) {
            throw BizException.of(ErrorCode.PRICE_MISSING, "课次缺少所属课程学科，无法生成收费单");
        }
        subjectCache.put(courseId, subjectId);
        return subjectId;
    }

    private Map<Long, List<Lesson>> groupBySubject(List<Lesson> lessons, Map<Long, Long> subjectCache) {
        Map<Long, List<Lesson>> grouped = new LinkedHashMap<>();
        for (Lesson lesson : lessons) {
            grouped.computeIfAbsent(subjectOf(lesson, subjectCache), k -> new ArrayList<>()).add(lesson);
        }
        return grouped;
    }

    private void writeLog(Bill bill, Long studentId, OperationAction action, String fromStatus, String toStatus,
                          String remark, Map<String, Object> extra, SourceClient src) {
        operationLogger.write(new OperationWriteCommand(
                bill.getTeacherId(), studentId, OperationObjectType.BILL, bill.getId(), action,
                fromStatus, toStatus, remark, support.toJson(extra), List.of(), src));
    }

    private static List<Lesson> concat(List<Lesson> a, List<Lesson> b) {
        List<Lesson> all = new ArrayList<>(a);
        all.addAll(b);
        all.sort(Comparator.comparing(Lesson::getId));
        return all;
    }
}
