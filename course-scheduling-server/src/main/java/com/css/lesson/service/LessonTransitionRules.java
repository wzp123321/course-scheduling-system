package com.css.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.billing.entity.BillItem;
import com.css.billing.mapper.BillItemMapper;
import com.css.common.enums.BillItemType;
import com.css.common.enums.DeductionState;
import com.css.common.enums.LessonOriginType;
import com.css.common.enums.LessonStatus;
import com.css.common.util.MoneyUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.student.entity.Course;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentPriceMapper;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 课次合法流转/实上/少上/折价共享计算组件（tasks 4.2 / 详设 5.4）。
 *
 * <p>状态服务（{@link LessonStateService}）和助手动作预览/确认重算共用本组件，
 * 保证“预览显示的”和“真实执行的”是同一套规则；本组件不做任何写操作。</p>
 */
@Component
public class LessonTransitionRules {

    private final LessonMapper lessonMapper;
    private final CourseMapper courseMapper;
    private final BillItemMapper billItemMapper;
    private final StudentPriceMapper studentPriceMapper;

    public LessonTransitionRules(LessonMapper lessonMapper, CourseMapper courseMapper,
                                 BillItemMapper billItemMapper, StudentPriceMapper studentPriceMapper) {
        this.lessonMapper = lessonMapper;
        this.courseMapper = courseMapper;
        this.billItemMapper = billItemMapper;
        this.studentPriceMapper = studentPriceMapper;
    }

    /** 部分上课计算结果（金额单位：分）。 */
    public record PartialLessonCalculation(int plannedMinutes, int actualMinutes, int shortMinutes,
                                           int unitPrice, int deductionAmount) {
    }

    /** 计划时长（用于辅助计算）；非法时沿用原 40001 语义。 */
    public int plannedMinutes(Lesson lesson) {
        Integer planned = lesson == null ? null : lesson.getPlannedMinutes();
        if (planned == null || planned <= 0) {
            throw BizException.param("actualMinutes", "计划时长非法，无法计算少上时长");
        }
        return planned;
    }

    /** 实上时长范围校验：1 ≤ actualMinutes < plannedMinutes，否则 40001；返回原实上时长。 */
    public int validateActualMinutes(Lesson lesson, int actualMinutes) {
        int planned = plannedMinutes(lesson);
        if (actualMinutes < 1 || actualMinutes >= planned) {
            throw BizException.param("actualMinutes",
                    "实上时长须大于等于 1 且小于计划时长 " + planned + " 分钟");
        }
        return actualMinutes;
    }

    /** 完整计算部分上课结果（先校验实上时长，再解析单价、计算少上/折价）；不写库。 */
    public PartialLessonCalculation calculatePartial(Lesson lesson, int actualMinutes) {
        int planned = plannedMinutes(lesson);
        validateActualMinutes(lesson, actualMinutes);
        int shortMinutes = planned - actualMinutes;
        int unitPrice = resolveDeductionUnitPrice(lesson);
        int deductionAmount = MoneyUtil.deduction(shortMinutes, planned, unitPrice);
        return new PartialLessonCalculation(planned, actualMinutes, shortMinutes, unitPrice, deductionAmount);
    }

    /** 部分上课折价金额（使用同一规则与同一单价解析）。 */
    public int deductionAmount(Lesson lesson, int actualMinutes) {
        return calculatePartial(lesson, actualMinutes).deductionAmount();
    }

    /**
     * 折价单价解析（唯一实现，从 LessonStateService 原样抽出）：
     * <ul>
     *   <li>lesson.billId != null：取该收费单中该学科（经 course.subjectId）的 bill_item 明细行，
     *       优先 item_type=NORMAL；无明细/单价为空 → 42210。</li>
     *   <li>lesson.billId == null：取该生该学科当前 student_price.unit_price；不存在 → 42210。</li>
     * </ul>
     */
    public int resolveDeductionUnitPrice(Lesson lesson) {
        if (lesson == null || lesson.getCourseId() == null) {
            throw BizException.of(ErrorCode.PRICE_MISSING, "缺少学科单价，无法计算少上折价");
        }
        Course course = courseMapper.selectById(lesson.getCourseId());
        if (course == null || course.getSubjectId() == null) {
            throw BizException.of(ErrorCode.PRICE_MISSING, "缺少学科单价，无法计算少上折价");
        }
        Long subjectId = course.getSubjectId();
        if (lesson.getBillId() != null) {
            List<BillItem> items = billItemMapper.selectList(new LambdaQueryWrapper<BillItem>()
                    .eq(BillItem::getBillId, lesson.getBillId())
                    .eq(BillItem::getSubjectId, subjectId)
                    .orderByAsc(BillItem::getId));
            if (items == null || items.isEmpty()) {
                throw BizException.of(ErrorCode.PRICE_MISSING, "收费单缺少该学科单价快照，无法计算少上折价");
            }
            BillItem chosen = items.get(0);
            for (BillItem item : items) {
                if (BillItemType.NORMAL.getCode().equals(item.getItemType())) {
                    chosen = item;
                    break;
                }
            }
            if (chosen.getUnitPrice() == null) {
                throw BizException.of(ErrorCode.PRICE_MISSING, "收费单缺少该学科单价快照，无法计算少上折价");
            }
            return chosen.getUnitPrice();
        }
        StudentPrice price = studentPriceMapper.selectOne(new LambdaQueryWrapper<StudentPrice>()
                .eq(StudentPrice::getStudentId, lesson.getStudentId())
                .eq(StudentPrice::getSubjectId, subjectId));
        if (price == null || price.getUnitPrice() == null) {
            throw BizException.of(ErrorCode.PRICE_MISSING, "学生缺少学科收费标准，无法计算少上折价");
        }
        return price.getUnitPrice();
    }

    /** 前置状态断言：必须 PENDING 且未暂停待排，否则 42201。 */
    public void assertPendingNotPaused(Lesson lesson) {
        if (lesson == null || !LessonStatus.PENDING.getCode().equals(lesson.getStatus())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "仅待上课课次可执行该操作");
        }
        if (Boolean.TRUE.equals(lesson.getPausedPending())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "暂停待排课次不可操作，请先恢复学生");
        }
    }

    /** 仅已完成或部分上课的课次可填写/维护课后记录，否则 42201（原 LessonService 语义）。 */
    public void assertNoteWritable(Lesson lesson) {
        String status = lesson == null ? null : lesson.getStatus();
        if (!LessonStatus.COMPLETED.getCode().equals(status) && !LessonStatus.PARTIAL.getCode().equals(status)) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "仅已完成或部分上课的课次可填写课后记录");
        }
    }

    /**
     * 后台纠错合法流转判断（与原 LessonStateService 的 correctTo* 一致）：
     * <ul>
     *   <li>targetStatus=LEAVE：当前须 COMPLETED/PARTIAL；PARTIAL 的折价状态必须为 null/PENDING，否则 42208。</li>
     *   <li>targetStatus=COMPLETED/PARTIAL：当前须 LEAVE，否则 42207；PARTIAL 时校验实上时长。</li>
     * </ul>
     * 对“请假 → 已完成/部分”还须由调用方确认存在仍待排的顺延子记录（{@link #requireDeferredChild}）。
     */
    public void assertCorrectionAllowed(Lesson lesson, String targetStatus, Integer actualMinutes) {
        String current = lesson == null ? null : lesson.getStatus();
        if (LessonStatus.LEAVE.getCode().equals(targetStatus)) {
            if (!LessonStatus.COMPLETED.getCode().equals(current) && !LessonStatus.PARTIAL.getCode().equals(current)) {
                throw BizException.of(ErrorCode.CORRECTION_NOT_ALLOWED, "仅已完成或部分上课的课次可改判为请假");
            }
            if (LessonStatus.PARTIAL.getCode().equals(current)) {
                String deductionState = lesson.getDeductionState();
                if (deductionState != null && !DeductionState.PENDING.getCode().equals(deductionState)) {
                    throw BizException.of(ErrorCode.DEDUCTION_ALREADY_BILLED);
                }
            }
            return;
        }
        if (LessonStatus.COMPLETED.getCode().equals(targetStatus)) {
            if (!LessonStatus.LEAVE.getCode().equals(current)) {
                throw BizException.of(ErrorCode.CORRECTION_NOT_ALLOWED, "仅请假课次可改判回已完成");
            }
            return;
        }
        if (LessonStatus.PARTIAL.getCode().equals(targetStatus)) {
            if (!LessonStatus.LEAVE.getCode().equals(current)) {
                throw BizException.of(ErrorCode.CORRECTION_NOT_ALLOWED, "仅请假课次可改判回部分上课");
            }
            if (actualMinutes == null) {
                throw BizException.param("actualMinutes", "目标状态为部分上课时实上时长不能为空");
            }
            validateActualMinutes(lesson, actualMinutes);
            return;
        }
        throw BizException.of(ErrorCode.CORRECTION_NOT_ALLOWED, "纠错目标状态仅支持 COMPLETED/PARTIAL/LEAVE");
    }

    /**
     * 实上时长纠错合法流转：当前与目标均须为 COMPLETED/PARTIAL，不含请假与待上课。
     * 目标为 PARTIAL 时必须校验实上时长；当前为 PARTIAL 时折价状态须为 null/PENDING，避免改动已入账或已转未挂账的折价。
     */
    public void assertActualCorrectionAllowed(Lesson lesson, String targetStatus, Integer actualMinutes) {
        String current = lesson == null ? null : lesson.getStatus();
        boolean currentDone = LessonStatus.COMPLETED.getCode().equals(current)
                || LessonStatus.PARTIAL.getCode().equals(current);
        boolean targetDone = LessonStatus.COMPLETED.getCode().equals(targetStatus)
                || LessonStatus.PARTIAL.getCode().equals(targetStatus);
        if (!currentDone || !targetDone) {
            throw BizException.of(ErrorCode.CORRECTION_NOT_ALLOWED,
                    "仅已完成或部分上课的课次可调整实上时长");
        }
        if (current.equals(targetStatus)) {
            if (LessonStatus.COMPLETED.getCode().equals(current)) {
                throw BizException.of(ErrorCode.CORRECTION_NOT_ALLOWED, "课次已是已完成，无需调整实上时长");
            }
        }
        if (LessonStatus.PARTIAL.getCode().equals(current)) {
            String deductionState = lesson.getDeductionState();
            if (deductionState != null && !DeductionState.PENDING.getCode().equals(deductionState)) {
                throw BizException.of(ErrorCode.DEDUCTION_ALREADY_BILLED,
                        "折价已入账或已转未挂账，不可调整该课次的实上时长");
            }
        }
        if (LessonStatus.PARTIAL.getCode().equals(targetStatus)) {
            if (actualMinutes == null) {
                throw BizException.param("actualMinutes", "目标状态为部分上课时实上时长不能为空");
            }
            validateActualMinutes(lesson, actualMinutes);
        }
    }

    /**
     * 查找该系统生成且仍为 DEFERRED_PENDING 的顺延待排子记录；不存在则 42209。
     * 与 LessonStateService 原实现一致（按 id DESC 取最早命中）。
     */
    public Lesson requireDeferredChild(Lesson lesson) {
        List<Lesson> children = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, lesson.getTeacherId())
                .eq(Lesson::getOriginType, LessonOriginType.DEFER.getCode())
                .eq(Lesson::getOriginLessonId, lesson.getId())
                .orderByDesc(Lesson::getId));
        if (children != null) {
            for (Lesson child : children) {
                if (LessonStatus.DEFERRED_PENDING.getCode().equals(child.getStatus())) {
                    return child;
                }
            }
        }
        throw BizException.of(ErrorCode.DEFERRED_ALREADY_HANDLED);
    }
}
