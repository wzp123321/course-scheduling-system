package com.css.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.css.billing.entity.BillItem;
import com.css.billing.mapper.BillItemMapper;
import com.css.common.enums.BillItemType;
import com.css.common.enums.DeductionState;
import com.css.common.enums.LessonOriginType;
import com.css.common.enums.LessonStatus;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.enums.SourceClient;
import com.css.common.log.OperationLogger;
import com.css.common.log.dto.LessonNoteCommand;
import com.css.common.log.dto.OpMeta;
import com.css.common.log.dto.OperationWriteCommand;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.util.MoneyUtil;
import com.css.common.util.MonthUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.lesson.entity.Lesson;
import com.css.lesson.entity.LessonNote;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.mapper.LessonNoteMapper;
import com.css.slot.entity.Slot;
import com.css.student.entity.Course;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 课次状态机（backend-design §3.5.2 流转表 1–14）：任何课次状态/时长/折价变更的唯一入口。
 * <p>每一行流转在同一事务内：更新 lesson（必要时新建顺延待排/新课次）、可选写 lesson_note、
 * 经 {@link OperationLogger#write} 写操作记录（objectType=LESSON，附件 ≤3）。</p>
 * <p>前置状态不满足统一抛 42201；纠错类按规则抛 42207/42208/42209；折价单价取不到抛 42210。</p>
 */
@Service
public class LessonStateService {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final LessonMapper lessonMapper;
    private final LessonNoteMapper lessonNoteMapper;
    private final CourseMapper courseMapper;
    private final BillItemMapper billItemMapper;
    private final StudentPriceMapper studentPriceMapper;
    private final OperationLogger operationLogger;
    private final ObjectMapper objectMapper;
    private final TeacherWriteLock teacherWriteLock;
    private final LessonTransitionRules transitionRules;

    public LessonStateService(LessonMapper lessonMapper,
                              LessonNoteMapper lessonNoteMapper,
                              CourseMapper courseMapper,
                              BillItemMapper billItemMapper,
                              StudentPriceMapper studentPriceMapper,
                              OperationLogger operationLogger,
                              ObjectMapper objectMapper,
                              TeacherWriteLock teacherWriteLock,
                              LessonTransitionRules transitionRules) {
        this.lessonMapper = lessonMapper;
        this.lessonNoteMapper = lessonNoteMapper;
        this.courseMapper = courseMapper;
        this.billItemMapper = billItemMapper;
        this.studentPriceMapper = studentPriceMapper;
        this.operationLogger = operationLogger;
        this.objectMapper = objectMapper;
        this.teacherWriteLock = teacherWriteLock;
        this.transitionRules = transitionRules;
    }

    /** 请假 / 暂停恢复结果：original=原课次（已转 LEAVE 或 DEFERRED_PENDING），deferred=顺延待排记录。 */
    public record DeferredResult(Lesson original, Lesson deferred) {
    }

    /**
     * 纠错结果：original=原课次（新状态）；
     * 改判请假时 deferredLesson=新生成顺延待排、cancelledDeferredLesson=null；
     * 改判回已完成/部分上课时 cancelledDeferredLesson=被撤销的顺延待排、deferredLesson=null。
     */
    public record CorrectResult(Lesson original, Lesson deferredLesson, Lesson cancelledDeferredLesson) {
    }

    /** 调课结果：original=原课次（RESCHEDULED），newLesson=新 PENDING 课次。 */
    public record RescheduleResult(Lesson original, Lesson newLesson) {
    }

    /** 顺延补课结果：originDeferred=原顺延待排（DEFERRED_SCHEDULED），newLesson=新 PENDING 课次（MAKEUP）。 */
    public record MakeupResult(Lesson originDeferred, Lesson newLesson) {
    }

    // ------------------------------------------------------------------ 流转 1：排课新增

    /**
     * 流转 #1 createOnSchedule：排课新增生成 PENDING 课次（完整时段快照），写 LESSON_CREATE（null→PENDING）。
     *
     * @param teacherId 数据所属教师
     * @param course    该生该学科 ACTIVE 课程
     * @param date      上课日期
     * @param slot      当前时段模板（快照来源）
     * @param source    来源端
     * @param remark    操作记录备注（如「排课新增」）
     */
    @Transactional(rollbackFor = Exception.class)
    public Lesson createOnSchedule(Long teacherId, Course course, LocalDate date, Slot slot,
                                   SourceClient source, String remark) {
        if (teacherId == null || course == null || date == null || slot == null) {
            throw new IllegalArgumentException("teacherId/course/date/slot 不能为空");
        }
        teacherWriteLock.lock(teacherId);
        Lesson lesson = new Lesson();
        lesson.setTeacherId(teacherId);
        lesson.setStudentId(course.getStudentId());
        lesson.setCourseId(course.getId());
        lesson.setLessonDate(date);
        lesson.setSlotId(slot.getId());
        lesson.setSlotName(slot.getName());
        lesson.setSlotStart(slot.getStartTime());
        lesson.setSlotEnd(slot.getEndTime());
        lesson.setPlannedMinutes(plannedMinutesOf(slot));
        lesson.setActualMinutes(null);
        lesson.setShortMinutes(0);
        lesson.setStatus(LessonStatus.PENDING.getCode());
        lesson.setBillId(null);
        lesson.setOriginType(LessonOriginType.NEW.getCode());
        lesson.setOriginLessonId(null);
        lesson.setPausedPending(false);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        lesson.setBelongMonth(MonthUtil.format(YearMonth.from(date)));
        lesson.setRemark(remark == null ? "" : remark);
        lessonMapper.insert(lesson);
        writeLog(lesson, OperationAction.LESSON_CREATE, null, LessonStatus.PENDING.getCode(),
                lesson.getRemark(), null, List.of(), source);
        return lesson;
    }

    // ------------------------------------------------------------------ 流转 2：完成

    /**
     * 流转 #2 complete：PENDING（未暂停待排）→ COMPLETED；actual=planned、short=0、deduction 清空；
     * 可选写课后记录；写 LESSON_COMPLETE（extra={"actualMinutes":planned}）。
     */
    @Transactional(rollbackFor = Exception.class)
    public Lesson complete(Lesson lesson, SourceClient source, OpMeta meta, LessonNoteCommand note) {
        lockCurrent(lesson);
        transitionRules.assertPendingNotPaused(lesson);
        OpMeta m = metaOf(meta);
        ExpectedLessonState expected = ExpectedLessonState.of(lesson).guardDeductionState();
        lesson.setStatus(LessonStatus.COMPLETED.getCode());
        lesson.setActualMinutes(lesson.getPlannedMinutes());
        lesson.setShortMinutes(0);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        persistGuarded(lesson, expected);
        saveOrUpdateNote(lesson.getId(), note, true);
        writeLog(lesson, OperationAction.LESSON_COMPLETE, LessonStatus.PENDING.getCode(),
                LessonStatus.COMPLETED.getCode(), remarkOf(m),
                toJson(single("actualMinutes", lesson.getPlannedMinutes())), attachmentsOf(m), source);
        return lesson;
    }

    // ------------------------------------------------------------------ 流转 3：部分上课

    /**
     * 流转 #3 partial：PENDING（未暂停待排）→ PARTIAL；1 ≤ actualMinutes < plannedMinutes（否则 40001）；
     * short = planned − actual；deductionAmount = MoneyUtil.deduction(short, planned, 单价)；deductionState=PENDING；
     * 可选写课后记录；写 LESSON_PARTIAL（extra={actualMinutes,shortMinutes,deductionAmount}）。
     */
    @Transactional(rollbackFor = Exception.class)
    public Lesson partial(Lesson lesson, SourceClient source, OpMeta meta, int actualMinutes, LessonNoteCommand note) {
        lockCurrent(lesson);
        transitionRules.assertPendingNotPaused(lesson);
        LessonTransitionRules.PartialLessonCalculation calc = transitionRules.calculatePartial(lesson, actualMinutes);
        int shortMinutes = calc.shortMinutes();
        int deductionAmount = calc.deductionAmount();
        OpMeta m = metaOf(meta);
        ExpectedLessonState expected = ExpectedLessonState.of(lesson).guardDeductionState();

        lesson.setStatus(LessonStatus.PARTIAL.getCode());
        lesson.setActualMinutes(actualMinutes);
        lesson.setShortMinutes(shortMinutes);
        lesson.setDeductionState(DeductionState.PENDING.getCode());
        lesson.setDeductionAmount(deductionAmount);
        persistGuarded(lesson, expected);
        saveOrUpdateNote(lesson.getId(), note, true);

        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("actualMinutes", actualMinutes);
        extra.put("shortMinutes", shortMinutes);
        extra.put("deductionAmount", deductionAmount);
        writeLog(lesson, OperationAction.LESSON_PARTIAL, LessonStatus.PENDING.getCode(),
                LessonStatus.PARTIAL.getCode(), remarkOf(m), toJson(extra), attachmentsOf(m), source);
        return lesson;
    }

    // ------------------------------------------------------------------ 流转 4：请假

    /**
     * 流转 #4 leave：PENDING（未暂停待排）→ 原课次 LEAVE + 新建 DEFERRED_PENDING 顺延待排
     * （继承 bill_id / belong_month / 时段快照，origin_type=DEFER、origin_lesson_id=原课次）。
     * 原：LESSON_LEAVE（绑定 OpMeta 备注/附件）；新：LESSON_DEFER_PENDING（null→DEFERRED_PENDING）。
     */
    @Transactional(rollbackFor = Exception.class)
    public DeferredResult leave(Lesson lesson, SourceClient source, OpMeta meta) {
        lockCurrent(lesson);
        transitionRules.assertPendingNotPaused(lesson);
        OpMeta m = metaOf(meta);
        ExpectedLessonState expected = ExpectedLessonState.of(lesson);
        lesson.setStatus(LessonStatus.LEAVE.getCode());
        lesson.setActualMinutes(null);
        lesson.setShortMinutes(0);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        persistGuarded(lesson, expected);
        writeLog(lesson, OperationAction.LESSON_LEAVE, LessonStatus.PENDING.getCode(),
                LessonStatus.LEAVE.getCode(), remarkOf(m), null, attachmentsOf(m), source,
                m.reasonType(), m.reasonDetail(), m.reasonSourceLogId());

        Lesson deferred = createDeferredFrom(lesson);
        writeLog(deferred, OperationAction.LESSON_DEFER_PENDING, null,
                LessonStatus.DEFERRED_PENDING.getCode(), "由课次 " + lesson.getId() + " 请假生成",
                null, List.of(), source);
        return new DeferredResult(lesson, deferred);
    }

    // ------------------------------------------------------------------ 流转 5–7：后台纠错

    /**
     * 流转 #5 correctToLeave：COMPLETED / PARTIAL → 原课次 LEAVE + 新建 DEFERRED_PENDING。
     * PARTIAL 时 deduction_state 必须为 null 或 PENDING，否则 42208；PENDING 时清空折价字段。
     */
    @Transactional(rollbackFor = Exception.class)
    public CorrectResult correctToLeave(Lesson lesson, SourceClient source, OpMeta meta, LessonNoteCommand note) {
        lockCurrent(lesson);
        String current = lesson.getStatus();
        transitionRules.assertCorrectionAllowed(lesson, LessonStatus.LEAVE.getCode(), null);
        OpMeta m = metaOf(meta);
        ExpectedLessonState expected = ExpectedLessonState.of(lesson).guardDeductionState();
        lesson.setStatus(LessonStatus.LEAVE.getCode());
        lesson.setActualMinutes(null);
        lesson.setShortMinutes(0);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        persistGuarded(lesson, expected);
        upsertNoteKeepExisting(lesson.getId(), note);
        writeLog(lesson, OperationAction.LESSON_CORRECT_TO_LEAVE, current,
                LessonStatus.LEAVE.getCode(), remarkOf(m), null, attachmentsOf(m), source,
                m.reasonType(), m.reasonDetail(), m.reasonSourceLogId());

        Lesson deferred = createDeferredFrom(lesson);
        writeLog(deferred, OperationAction.LESSON_DEFER_PENDING, null,
                LessonStatus.DEFERRED_PENDING.getCode(), "由课次 " + lesson.getId() + " 请假生成",
                null, List.of(), source);
        return new CorrectResult(lesson, deferred, null);
    }

    /**
     * 流转 #6 correctToCompleted：LEAVE → COMPLETED，同时撤销该系统生成的顺延待排子记录（→ CANCELLED）。
     * 不存在仍为 DEFERRED_PENDING 的子记录（已补/已撤销/无）→ 42209。
     */
    @Transactional(rollbackFor = Exception.class)
    public CorrectResult correctToCompleted(Lesson lesson, SourceClient source, OpMeta meta, LessonNoteCommand note) {
        lockCurrent(lesson);
        transitionRules.assertCorrectionAllowed(lesson, LessonStatus.COMPLETED.getCode(), null);
        Lesson child = transitionRules.requireDeferredChild(lesson);
        OpMeta m = metaOf(meta);
        ExpectedLessonState childExpected = ExpectedLessonState.of(child);
        ExpectedLessonState lessonExpected = ExpectedLessonState.of(lesson).guardDeductionState();

        child.setStatus(LessonStatus.CANCELLED.getCode());
        child.setRemark("纠错撤销顺延待排");
        persistGuarded(child, childExpected);
        writeLog(child, OperationAction.LESSON_CORRECT_CANCEL_DEFER, LessonStatus.DEFERRED_PENDING.getCode(),
                LessonStatus.CANCELLED.getCode(), "原课次 " + lesson.getId() + " 纠错回已完成，撤销顺延待排",
                null, List.of(), source);

        lesson.setStatus(LessonStatus.COMPLETED.getCode());
        lesson.setActualMinutes(lesson.getPlannedMinutes());
        lesson.setShortMinutes(0);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        persistGuarded(lesson, lessonExpected);
        upsertNoteKeepExisting(lesson.getId(), note);
        writeLog(lesson, OperationAction.LESSON_CORRECT_TO_COMPLETED, LessonStatus.LEAVE.getCode(),
                LessonStatus.COMPLETED.getCode(), remarkOf(m), null, attachmentsOf(m), source);
        return new CorrectResult(lesson, null, child);
    }

    /**
     * 流转 #7 correctToPartial：LEAVE → PARTIAL，同时撤销顺延待排子记录（→ CANCELLED）；
     * 折价按 resolveDeductionUnitPrice 重新计算并置 deduction_state=PENDING。
     */
    @Transactional(rollbackFor = Exception.class)
    public CorrectResult correctToPartial(Lesson lesson, SourceClient source, OpMeta meta,
                                          int actualMinutes, LessonNoteCommand note) {
        lockCurrent(lesson);
        transitionRules.assertCorrectionAllowed(lesson, LessonStatus.PARTIAL.getCode(), actualMinutes);
        Lesson child = transitionRules.requireDeferredChild(lesson);
        LessonTransitionRules.PartialLessonCalculation calc = transitionRules.calculatePartial(lesson, actualMinutes);
        int shortMinutes = calc.shortMinutes();
        int deductionAmount = calc.deductionAmount();
        OpMeta m = metaOf(meta);
        ExpectedLessonState childExpected = ExpectedLessonState.of(child);
        ExpectedLessonState lessonExpected = ExpectedLessonState.of(lesson).guardDeductionState();

        child.setStatus(LessonStatus.CANCELLED.getCode());
        child.setRemark("纠错撤销顺延待排");
        persistGuarded(child, childExpected);
        writeLog(child, OperationAction.LESSON_CORRECT_CANCEL_DEFER, LessonStatus.DEFERRED_PENDING.getCode(),
                LessonStatus.CANCELLED.getCode(), "原课次 " + lesson.getId() + " 纠错回部分上课，撤销顺延待排",
                null, List.of(), source);

        // 先清残留折价状态，再按本次实上时长写入新折价
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        lesson.setShortMinutes(0);
        lesson.setActualMinutes(null);
        lesson.setStatus(LessonStatus.PARTIAL.getCode());
        lesson.setActualMinutes(actualMinutes);
        lesson.setShortMinutes(shortMinutes);
        lesson.setDeductionState(DeductionState.PENDING.getCode());
        lesson.setDeductionAmount(deductionAmount);
        persistGuarded(lesson, lessonExpected);
        upsertNoteKeepExisting(lesson.getId(), note);

        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("actualMinutes", actualMinutes);
        extra.put("shortMinutes", shortMinutes);
        extra.put("deductionAmount", deductionAmount);
        writeLog(lesson, OperationAction.LESSON_CORRECT_TO_PARTIAL, LessonStatus.LEAVE.getCode(),
                LessonStatus.PARTIAL.getCode(), remarkOf(m), toJson(extra), attachmentsOf(m), source);
        return new CorrectResult(lesson, null, child);
    }

    /**
     * 实上时长纠错：仅处理 COMPLETED 与 PARTIAL 之间的改判及 PARTIAL 重算，不涉及顺延子记录。
     * 目标为 COMPLETED 时清除实上/少上与折价；目标为 PARTIAL 时按新实上时长重算并重置为 PENDING。
     */
    @Transactional(rollbackFor = Exception.class)
    public CorrectResult correctActual(Lesson lesson, SourceClient source, OpMeta meta, String targetStatus,
                                       Integer actualMinutes, LessonNoteCommand note) {
        lockCurrent(lesson);
        transitionRules.assertActualCorrectionAllowed(lesson, targetStatus, actualMinutes);
        String current = lesson.getStatus();
        OpMeta m = metaOf(meta);
        ExpectedLessonState expected = ExpectedLessonState.of(lesson).guardDeductionState();
        if (LessonStatus.COMPLETED.getCode().equals(targetStatus)) {
            lesson.setStatus(LessonStatus.COMPLETED.getCode());
            lesson.setActualMinutes(lesson.getPlannedMinutes());
            lesson.setShortMinutes(0);
            lesson.setDeductionState(null);
            lesson.setDeductionAmount(0);
            persistGuarded(lesson, expected);
            upsertNoteKeepExisting(lesson.getId(), note);
            writeLog(lesson, OperationAction.LESSON_CORRECT_TO_COMPLETED, current,
                    LessonStatus.COMPLETED.getCode(), remarkOf(m), null, attachmentsOf(m), source);
            return new CorrectResult(lesson, null, null);
        }
        int actual = actualMinutes;
        LessonTransitionRules.PartialLessonCalculation calc = transitionRules.calculatePartial(lesson, actual);
        lesson.setStatus(LessonStatus.PARTIAL.getCode());
        lesson.setActualMinutes(actual);
        lesson.setShortMinutes(calc.shortMinutes());
        lesson.setDeductionState(DeductionState.PENDING.getCode());
        lesson.setDeductionAmount(calc.deductionAmount());
        persistGuarded(lesson, expected);
        upsertNoteKeepExisting(lesson.getId(), note);
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("actualMinutes", actual);
        extra.put("shortMinutes", calc.shortMinutes());
        extra.put("deductionAmount", calc.deductionAmount());
        writeLog(lesson, OperationAction.LESSON_CORRECT_TO_PARTIAL, current,
                LessonStatus.PARTIAL.getCode(), remarkOf(m), toJson(extra), attachmentsOf(m), source);
        return new CorrectResult(lesson, null, null);
    }

    // ------------------------------------------------------------------ 流转 8：调课

    /**
     * 流转 #8 reschedule：PENDING（未暂停待排）→ 原课次 RESCHEDULED（remark「调至 …」）+ 新 PENDING 课次
     * （目标时段快照、继承 bill_id、origin_type=RESCHEDULE、origin_lesson_id=原课次）；仅允许同月调课（否则 42201）。
     */
    @Transactional(rollbackFor = Exception.class)
    public RescheduleResult reschedule(Lesson lesson, LocalDate toDate, Slot toSlot,
                                       SourceClient source, OpMeta meta) {
        lockCurrent(lesson);
        transitionRules.assertPendingNotPaused(lesson);
        if (toDate == null || toSlot == null) {
            throw new IllegalArgumentException("toDate/toSlot 不能为空");
        }
        LocalDate fromDate = lesson.getLessonDate();
        if (fromDate == null || !YearMonth.from(toDate).equals(YearMonth.from(fromDate))) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "跨月调课不允许，请走顺延");
        }
        OpMeta m = metaOf(meta);
        ExpectedLessonState expected = ExpectedLessonState.of(lesson);

        // remark 格式：调至 {toDate} {slotName} {start}-{end}
        String remark = "调至 " + toDate + " " + toSlot.getName() + " "
                + formatTime(toSlot.getStartTime()) + "-" + formatTime(toSlot.getEndTime());
        lesson.setStatus(LessonStatus.RESCHEDULED.getCode());
        lesson.setRemark(remark);
        persistGuarded(lesson, expected);

        Lesson newLesson = new Lesson();
        newLesson.setTeacherId(lesson.getTeacherId());
        newLesson.setStudentId(lesson.getStudentId());
        newLesson.setCourseId(lesson.getCourseId());
        newLesson.setLessonDate(toDate);
        newLesson.setSlotId(toSlot.getId());
        newLesson.setSlotName(toSlot.getName());
        newLesson.setSlotStart(toSlot.getStartTime());
        newLesson.setSlotEnd(toSlot.getEndTime());
        newLesson.setPlannedMinutes(plannedMinutesOf(toSlot));
        newLesson.setActualMinutes(null);
        newLesson.setShortMinutes(0);
        newLesson.setStatus(LessonStatus.PENDING.getCode());
        newLesson.setBillId(lesson.getBillId());
        newLesson.setOriginType(LessonOriginType.RESCHEDULE.getCode());
        newLesson.setOriginLessonId(lesson.getId());
        newLesson.setPausedPending(false);
        newLesson.setDeductionState(null);
        newLesson.setDeductionAmount(0);
        newLesson.setBelongMonth(MonthUtil.format(YearMonth.from(toDate)));
        newLesson.setRemark("");
        lessonMapper.insert(newLesson);

        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("toDate", toDate.toString());
        extra.put("toSlotId", toSlot.getId());
        extra.put("toSlotName", toSlot.getName());
        writeLog(lesson, OperationAction.LESSON_RESCHEDULE, LessonStatus.PENDING.getCode(),
                LessonStatus.RESCHEDULED.getCode(), remarkOf(m), toJson(extra), attachmentsOf(m), source);
        writeLog(newLesson, OperationAction.LESSON_CREATE, null, LessonStatus.PENDING.getCode(),
                "调课生成，自课次 " + lesson.getId(), null, List.of(), source);
        return new RescheduleResult(lesson, newLesson);
    }

    // ------------------------------------------------------------------ 流转 9：取消排课

    /**
     * 流转 #9 cancelUnbilled：PENDING（未暂停待排）且 bill_id 为空（否则 42204）→ CANCELLED（remark「取消排课」）。
     */
    @Transactional(rollbackFor = Exception.class)
    public Lesson cancelUnbilled(Lesson lesson, SourceClient source, OpMeta meta) {
        lockCurrent(lesson);
        transitionRules.assertPendingNotPaused(lesson);
        if (lesson.getBillId() != null) {
            throw BizException.of(ErrorCode.LESSON_BILLED_CANNOT_CANCEL);
        }
        OpMeta m = metaOf(meta);
        ExpectedLessonState expected = ExpectedLessonState.of(lesson).requireBillIdNull();
        lesson.setStatus(LessonStatus.CANCELLED.getCode());
        lesson.setRemark("取消排课");
        persistGuarded(lesson, expected);
        writeLog(lesson, OperationAction.LESSON_CANCEL, LessonStatus.PENDING.getCode(),
                LessonStatus.CANCELLED.getCode(), remarkOf(m), null, attachmentsOf(m), source);
        return lesson;
    }

    // ------------------------------------------------------------------ 流转 10：顺延

    /**
     * 流转 #10 defer：PENDING（未暂停待排）→ 原课次 CANCELLED（remark「顺延下月」）+ 新 DEFERRED_PENDING
     * （继承 bill_id / belong_month / 快照，origin_type=DEFER、origin_lesson_id=原课次）。返回新 DEFERRED_PENDING 记录。
     */
    @Transactional(rollbackFor = Exception.class)
    public Lesson defer(Lesson lesson, SourceClient source, OpMeta meta) {
        lockCurrent(lesson);
        transitionRules.assertPendingNotPaused(lesson);
        OpMeta m = metaOf(meta);
        ExpectedLessonState expected = ExpectedLessonState.of(lesson);
        lesson.setStatus(LessonStatus.CANCELLED.getCode());
        lesson.setRemark("顺延下月");
        persistGuarded(lesson, expected);

        Lesson deferred = createDeferredFrom(lesson);
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("deferredLessonId", deferred.getId());
        writeLog(lesson, OperationAction.LESSON_DEFER, LessonStatus.PENDING.getCode(),
                LessonStatus.CANCELLED.getCode(), remarkOf(m), toJson(extra), attachmentsOf(m), source);
        writeLog(deferred, OperationAction.LESSON_DEFER_PENDING, null,
                LessonStatus.DEFERRED_PENDING.getCode(), "由课次 " + lesson.getId() + " 顺延生成",
                null, List.of(), source);
        return deferred;
    }

    // ------------------------------------------------------------------ 流转 11：顺延补课

    /**
     * 流转 #11 makeupFromDeferred：DEFERRED_PENDING → 原记录 DEFERRED_SCHEDULED（归档 remark）+ 新 PENDING 课次
     * （origin_type=MAKEUP、origin_lesson_id=原待排、继承 bill_id、course_id=activeCourse.id、belong_month=落点日期所在月）。
     */
    @Transactional(rollbackFor = Exception.class)
    public MakeupResult makeupFromDeferred(Lesson originDeferred, LocalDate date, Slot slot, Course activeCourse,
                                           SourceClient source, OpMeta meta) {
        lockCurrent(originDeferred);
        if (originDeferred == null || !LessonStatus.DEFERRED_PENDING.getCode().equals(originDeferred.getStatus())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "仅顺延待排记录可补课");
        }
        if (date == null || slot == null || activeCourse == null) {
            throw new IllegalArgumentException("date/slot/activeCourse 不能为空");
        }
        if (!"ACTIVE".equals(activeCourse.getStatus())
                || !Objects.equals(activeCourse.getStudentId(), originDeferred.getStudentId())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "学生非在读或无该学科在读课程");
        }
        Course originCourse = courseMapper.selectById(originDeferred.getCourseId());
        if (originCourse != null && !Objects.equals(originCourse.getSubjectId(), activeCourse.getSubjectId())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "补课课程学科与原课次不一致");
        }
        OpMeta m = metaOf(meta);

        Lesson newLesson = new Lesson();
        newLesson.setTeacherId(originDeferred.getTeacherId());
        newLesson.setStudentId(originDeferred.getStudentId());
        newLesson.setCourseId(activeCourse.getId());
        newLesson.setLessonDate(date);
        newLesson.setSlotId(slot.getId());
        newLesson.setSlotName(slot.getName());
        newLesson.setSlotStart(slot.getStartTime());
        newLesson.setSlotEnd(slot.getEndTime());
        newLesson.setPlannedMinutes(plannedMinutesOf(slot));
        newLesson.setActualMinutes(null);
        newLesson.setShortMinutes(0);
        newLesson.setStatus(LessonStatus.PENDING.getCode());
        newLesson.setBillId(originDeferred.getBillId());
        newLesson.setOriginType(LessonOriginType.MAKEUP.getCode());
        newLesson.setOriginLessonId(originDeferred.getId());
        newLesson.setPausedPending(false);
        newLesson.setDeductionState(null);
        newLesson.setDeductionAmount(0);
        newLesson.setBelongMonth(MonthUtil.format(YearMonth.from(date)));
        newLesson.setRemark("");
        lessonMapper.insert(newLesson);

        String timeRange = formatTime(slot.getStartTime()) + "-" + formatTime(slot.getEndTime());
        ExpectedLessonState expected = ExpectedLessonState.of(originDeferred);
        originDeferred.setStatus(LessonStatus.DEFERRED_SCHEDULED.getCode());
        originDeferred.setRemark("补至 " + date + " " + slot.getName() + " " + timeRange + "（课次 " + newLesson.getId() + "）");
        persistGuarded(originDeferred, expected);

        writeLog(originDeferred, OperationAction.LESSON_MAKEUP_ARCHIVE, LessonStatus.DEFERRED_PENDING.getCode(),
                LessonStatus.DEFERRED_SCHEDULED.getCode(),
                "顺延补课：补至 " + date + " " + slot.getName() + "，新课次 " + newLesson.getId(),
                null, List.of(), source);
        String remark = hasText(m.remark()) ? m.remark() : "顺延补课，自待排课次 " + originDeferred.getId();
        writeLog(newLesson, OperationAction.LESSON_MAKEUP_APPLY, null, LessonStatus.PENDING.getCode(),
                remark, null, attachmentsOf(m), source);
        return new MakeupResult(originDeferred, newLesson);
    }

    // ------------------------------------------------------------------ 流转 12：暂停待排标记

    /**
     * 流转 #12 markPausePending：PENDING（未暂停待排）→ paused_pending=1（状态/日期/belong_month 不变），
     * 写 LESSON_PAUSE_PENDING（PENDING→PENDING，remark「学生暂停，标记暂停待排」）。
     */
    @Transactional(rollbackFor = Exception.class)
    public void markPausePending(Lesson lesson, SourceClient source) {
        markPausePending(lesson, source, null, null, null);
    }

    /**
     * 暂停联动重载：主 STUDENT_PAUSE 记录写入原因与附件后，把同一原因快照到本课次记录；
     * reasonSourceLogId 指向主记录，附件不重复绑定。
     */
    @Transactional(rollbackFor = Exception.class)
    public void markPausePending(Lesson lesson, SourceClient source, String reasonType,
                                 String reasonDetail, Long reasonSourceLogId) {
        lockCurrent(lesson);
        transitionRules.assertPendingNotPaused(lesson);
        ExpectedLessonState expected = ExpectedLessonState.of(lesson);
        lesson.setPausedPending(true);
        persistGuarded(lesson, expected);
        writeLog(lesson, OperationAction.LESSON_PAUSE_PENDING, LessonStatus.PENDING.getCode(),
                LessonStatus.PENDING.getCode(), "学生暂停，标记暂停待排", null, List.of(), source,
                reasonType, reasonDetail, reasonSourceLogId);
    }

    // ------------------------------------------------------------------ 流转 13：暂停恢复

    /**
     * 流转 #13 resumePausedToDeferred：PENDING 且 paused_pending=1 → 清标记转 DEFERRED_PENDING（lesson_date=null，
     * belong_month / bill_id / 时段快照 / origin_type / origin_lesson_id 保留），写 LESSON_PAUSE_RESUME。
     */
    @Transactional(rollbackFor = Exception.class)
    public DeferredResult resumePausedToDeferred(Lesson lesson, SourceClient source) {
        return resumePausedToDeferred(lesson, source, null, null, null);
    }

    /** 暂停恢复重载：恢复记录沿用暂停主记录的原因快照与附件来源。 */
    @Transactional(rollbackFor = Exception.class)
    public DeferredResult resumePausedToDeferred(Lesson lesson, SourceClient source, String reasonType,
                                                 String reasonDetail, Long reasonSourceLogId) {
        lockCurrent(lesson);
        if (lesson == null || !LessonStatus.PENDING.getCode().equals(lesson.getStatus())
                || !Boolean.TRUE.equals(lesson.getPausedPending())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "仅暂停待排课次可恢复转入顺延待排");
        }
        ExpectedLessonState expected = ExpectedLessonState.of(lesson);
        lesson.setPausedPending(false);
        lesson.setStatus(LessonStatus.DEFERRED_PENDING.getCode());
        if (lesson.getDeferredFromDate() == null) {
            lesson.setDeferredFromDate(lesson.getLessonDate());
        }
        lesson.setLessonDate(null);
        persistGuarded(lesson, expected);
        writeLog(lesson, OperationAction.LESSON_PAUSE_RESUME, LessonStatus.PENDING.getCode(),
                LessonStatus.DEFERRED_PENDING.getCode(), "暂停恢复，转入顺延待排", null, List.of(), source,
                reasonType, reasonDetail, reasonSourceLogId);
        return new DeferredResult(lesson, lesson);
    }

    // ------------------------------------------------------------------ 流转 14：退课作废

    /**
     * 流转 #14 voidForWithdraw：活记录（PENDING 含暂停待排 / COMPLETED / PARTIAL / DEFERRED_PENDING）→ CANCELLED；
     * paused_pending 清 0，remark=reason；写 LESSON_WITHDRAW_CANCEL（原状态→CANCELLED，不绑定附件）。
     */
    @Transactional(rollbackFor = Exception.class)
    public void voidForWithdraw(Lesson lesson, SourceClient source, String reason) {
        lockCurrent(lesson);
        String current = lesson == null ? null : lesson.getStatus();
        if (!LessonQuery.isLive(current)) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "仅活记录课次可退课作废");
        }
        ExpectedLessonState expected = ExpectedLessonState.of(lesson);
        lesson.setStatus(LessonStatus.CANCELLED.getCode());
        lesson.setPausedPending(false);
        lesson.setRemark(reason == null ? "" : reason);
        persistGuarded(lesson, expected);
        writeLog(lesson, OperationAction.LESSON_WITHDRAW_CANCEL, current, LessonStatus.CANCELLED.getCode(),
                lesson.getRemark(), null, List.of(), source);
    }

    // ------------------------------------------------------------------ 折价单价解析（唯一实现）

    /**
     * 折价单价解析（backend-design §3.5.2 / §4.5，唯一实现）：
     * <ul>
     *   <li>lesson.billId != null：取该收费单中该学科（经 course.subjectId）的 bill_item 明细行，优先 item_type=NORMAL，
     *       否则取任一行，返回其 unit_price 单价快照；该单该学科无明细行 → 42210。</li>
     *   <li>lesson.billId == null：取该生该学科当前 student_price.unit_price；不存在 → 42210。</li>
     * </ul>
     */
    public int resolveDeductionUnitPrice(Lesson lesson) {
        return transitionRules.resolveDeductionUnitPrice(lesson);
    }

    // ------------------------------------------------------------------ 内部工具

    /** 前置状态断言：必须 PENDING 且未暂停待排，否则 42201。 */
    private void assertPendingAndNotPaused(Lesson lesson) {
        if (lesson == null || !LessonStatus.PENDING.getCode().equals(lesson.getStatus())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "仅待上课课次可执行该操作");
        }
        if (Boolean.TRUE.equals(lesson.getPausedPending())) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "暂停待排课次不可操作，请先恢复学生");
        }
    }

    /** 实上时长范围校验：1 ≤ actualMinutes < plannedMinutes，否则 40001。 */
    private void validateActualMinutes(int actualMinutes, int plannedMinutes) {
        if (plannedMinutes <= 0) {
            throw BizException.param("actualMinutes", "计划时长非法，无法计算少上时长");
        }
        if (actualMinutes < 1 || actualMinutes >= plannedMinutes) {
            throw BizException.param("actualMinutes",
                    "实上时长须大于等于 1 且小于计划时长 " + plannedMinutes + " 分钟");
        }
    }

    private int plannedOf(Lesson lesson) {
        Integer planned = lesson.getPlannedMinutes();
        if (planned == null || planned <= 0) {
            throw BizException.param("actualMinutes", "计划时长非法，无法计算少上时长");
        }
        return planned;
    }

    /** 从原课次生成一条 DEFERRED_PENDING 顺延待排记录（流转 #4/#5/#10 共用）。 */
    private Lesson createDeferredFrom(Lesson origin) {
        Lesson deferred = new Lesson();
        deferred.setTeacherId(origin.getTeacherId());
        deferred.setStudentId(origin.getStudentId());
        deferred.setCourseId(origin.getCourseId());
        deferred.setLessonDate(null);
        deferred.setSlotId(origin.getSlotId());
        deferred.setSlotName(origin.getSlotName());
        deferred.setSlotStart(origin.getSlotStart());
        deferred.setSlotEnd(origin.getSlotEnd());
        deferred.setPlannedMinutes(origin.getPlannedMinutes());
        deferred.setActualMinutes(null);
        deferred.setShortMinutes(0);
        deferred.setStatus(LessonStatus.DEFERRED_PENDING.getCode());
        deferred.setBillId(origin.getBillId());
        deferred.setOriginType(LessonOriginType.DEFER.getCode());
        deferred.setOriginLessonId(origin.getId());
        deferred.setDeferredFromDate(origin.getDeferredFromDate() != null
                ? origin.getDeferredFromDate() : origin.getLessonDate());
        deferred.setPausedPending(false);
        deferred.setDeductionState(null);
        deferred.setDeductionAmount(0);
        deferred.setBelongMonth(belongMonthOf(origin));
        deferred.setRemark("");
        lessonMapper.insert(deferred);
        return deferred;
    }

    private String belongMonthOf(Lesson lesson) {
        if (lesson.getBelongMonth() != null && !lesson.getBelongMonth().isBlank()) {
            return lesson.getBelongMonth();
        }
        if (lesson.getLessonDate() == null) {
            throw new IllegalStateException("课次缺少归属月份，无法生成顺延待排: lessonId=" + lesson.getId());
        }
        return MonthUtil.format(YearMonth.from(lesson.getLessonDate()));
    }

    /** 查找该系统生成且仍为 DEFERRED_PENDING 的顺延待排子记录，否则 42209。 */
    private Lesson requireDeferredChild(Lesson lesson) {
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

    /**
     * 带期望快照的条件更新（可写 NULL：lesson_date / actual_minutes / deduction_state 等）：
     * WHERE id + teacher_id + 变更前 status/paused_pending（按需再带 deduction_state、bill_id IS NULL）。
     * 影响行数不为 1 说明课次已被其他写链路改变：取消遇已计费抛 42204，其余抛 42201。
     */
    private void persistGuarded(Lesson lesson, ExpectedLessonState expected) {
        LambdaUpdateWrapper<Lesson> wrapper = new LambdaUpdateWrapper<Lesson>()
                .eq(Lesson::getId, lesson.getId())
                .eq(Lesson::getTeacherId, lesson.getTeacherId())
                .eq(Lesson::getStatus, expected.status())
                .eq(Lesson::getPausedPending, expected.pausedPending());
        if (expected.deductionGuarded()) {
            if (expected.deductionState() == null) {
                wrapper.isNull(Lesson::getDeductionState);
            } else {
                wrapper.eq(Lesson::getDeductionState, expected.deductionState());
            }
        }
        if (expected.billIdMustBeNull()) {
            wrapper.isNull(Lesson::getBillId);
        }
        wrapper
                .set(Lesson::getLessonDate, lesson.getLessonDate())
                .set(Lesson::getSlotId, lesson.getSlotId())
                .set(Lesson::getSlotName, lesson.getSlotName())
                .set(Lesson::getSlotStart, lesson.getSlotStart())
                .set(Lesson::getSlotEnd, lesson.getSlotEnd())
                .set(Lesson::getPlannedMinutes, lesson.getPlannedMinutes())
                .set(Lesson::getActualMinutes, lesson.getActualMinutes())
                .set(Lesson::getShortMinutes, lesson.getShortMinutes() == null ? 0 : lesson.getShortMinutes())
                .set(Lesson::getStatus, lesson.getStatus())
                .set(Lesson::getBillId, lesson.getBillId())
                .set(Lesson::getOriginType, lesson.getOriginType())
                .set(Lesson::getOriginLessonId, lesson.getOriginLessonId())
                .set(Lesson::getDeferredFromDate, lesson.getDeferredFromDate())
                .set(Lesson::getPausedPending, Boolean.TRUE.equals(lesson.getPausedPending()))
                .set(Lesson::getDeductionState, lesson.getDeductionState())
                .set(Lesson::getDeductionAmount, lesson.getDeductionAmount() == null ? 0 : lesson.getDeductionAmount())
                .set(Lesson::getBelongMonth, lesson.getBelongMonth())
                .set(Lesson::getRemark, lesson.getRemark() == null ? "" : lesson.getRemark());
        int rows = lessonMapper.update(null, wrapper);
        if (rows != 1) {
            if (expected.billIdMustBeNull()) {
                Lesson latest = lessonMapper.selectById(lesson.getId());
                if (latest != null && latest.getBillId() != null) {
                    throw BizException.of(ErrorCode.LESSON_BILLED_CANNOT_CANCEL);
                }
            }
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "课次状态已变化，请刷新后重试");
        }
    }

    /** 写链路锁内重读：先取教师锁，再按主键 + 教师锁定课次行，并把最新值回填到调用方持有的对象。 */
    private Lesson lockCurrent(Lesson lesson) {
        if (lesson == null) {
            return null;
        }
        teacherWriteLock.lock(lesson.getTeacherId());
        Lesson fresh = lessonMapper.selectForUpdate(lesson.getId(), lesson.getTeacherId());
        if (fresh == null) {
            throw BizException.notFound("课次");
        }
        BeanUtils.copyProperties(fresh, lesson);
        return lesson;
    }

    /** 状态流转前的期望快照：作为条件更新的 WHERE 谓词，防止丢失更新与重复流转。 */
    private record ExpectedLessonState(String status, boolean pausedPending, String deductionState,
                                       boolean deductionGuarded, boolean billIdMustBeNull) {
        static ExpectedLessonState of(Lesson lesson) {
            return new ExpectedLessonState(lesson.getStatus(), Boolean.TRUE.equals(lesson.getPausedPending()),
                    lesson.getDeductionState(), false, false);
        }

        ExpectedLessonState guardDeductionState() {
            return new ExpectedLessonState(status, pausedPending, deductionState, true, billIdMustBeNull);
        }

        ExpectedLessonState requireBillIdNull() {
            return new ExpectedLessonState(status, pausedPending, deductionState, deductionGuarded, true);
        }
    }

    /**
     * 课后记录写入（backend-design §3.5.2 补充规则）：note 为空或三项全空直接返回；
     * 已存在且 updateIfExists=true 时覆盖三项，不存在时 insert。
     */
    private void saveOrUpdateNote(Long lessonId, LessonNoteCommand note, boolean updateIfExists) {
        if (note == null || note.isBlank()) {
            return;
        }
        LessonNote existing = findNote(lessonId);
        if (existing == null) {
            if (insertNote(lessonId, note)) {
                return;
            }
            existing = findNote(lessonId);
            if (existing == null) {
                throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "课后记录已变化，请刷新后重试");
            }
            if (!updateIfExists) {
                return;
            }
        }
        existing.setContent(emptyIfNull(note.content()));
        existing.setHomework(emptyIfNull(note.homework()));
        existing.setFeedback(emptyIfNull(note.feedback()));
        updateNoteGuarded(existing);
    }

    /**
     * 纠错场景的课后记录写入（api-contract.md §7.4）：原课次已有记录时仅用非空字段覆盖，无记录时非全空则创建。
     */
    private void upsertNoteKeepExisting(Long lessonId, LessonNoteCommand note) {
        if (note == null || note.isBlank()) {
            return;
        }
        LessonNote existing = findNote(lessonId);
        if (existing == null) {
            if (insertNote(lessonId, note)) {
                return;
            }
            existing = findNote(lessonId);
            if (existing == null) {
                throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "课后记录已变化，请刷新后重试");
            }
        }
        if (hasText(note.content())) {
            existing.setContent(note.content());
        }
        if (hasText(note.homework())) {
            existing.setHomework(note.homework());
        }
        if (hasText(note.feedback())) {
            existing.setFeedback(note.feedback());
        }
        updateNoteGuarded(existing);
    }

    private boolean insertNote(Long lessonId, LessonNoteCommand note) {
        LessonNote row = new LessonNote();
        row.setLessonId(lessonId);
        row.setContent(emptyIfNull(note.content()));
        row.setHomework(emptyIfNull(note.homework()));
        row.setFeedback(emptyIfNull(note.feedback()));
        try {
            lessonNoteMapper.insert(row);
            return true;
        } catch (DuplicateKeyException ex) {
            // uk_lesson_note_lesson 兜底：并发补录时退化为更新/保留已有记录
            return false;
        }
    }

    /** 更新课后记录：WHERE id + lesson_id，并按影响行数判断是否已被并发修改。 */
    private void updateNoteGuarded(LessonNote existing) {
        int rows = lessonNoteMapper.update(null, new LambdaUpdateWrapper<LessonNote>()
                .eq(LessonNote::getId, existing.getId())
                .eq(LessonNote::getLessonId, existing.getLessonId())
                .set(LessonNote::getContent, existing.getContent())
                .set(LessonNote::getHomework, existing.getHomework())
                .set(LessonNote::getFeedback, existing.getFeedback()));
        if (rows != 1) {
            throw BizException.of(ErrorCode.STATE_NOT_ALLOWED, "课后记录已变化，请刷新后重试");
        }
    }

    private LessonNote findNote(Long lessonId) {
        return lessonNoteMapper.selectOne(new LambdaQueryWrapper<LessonNote>()
                .eq(LessonNote::getLessonId, lessonId));
    }

    private void writeLog(Lesson lesson, OperationAction action, String fromStatus, String toStatus,
                          String remark, String extra, List<Long> attachmentIds, SourceClient source) {
        writeLog(lesson, action, fromStatus, toStatus, remark, extra, attachmentIds, source,
                null, null, null);
    }

    private void writeLog(Lesson lesson, OperationAction action, String fromStatus, String toStatus,
                          String remark, String extra, List<Long> attachmentIds, SourceClient source,
                          String reasonType, String reasonDetail, Long reasonSourceLogId) {
        operationLogger.write(new OperationWriteCommand(
                lesson.getTeacherId(), lesson.getStudentId(),
                OperationObjectType.LESSON, lesson.getId(), action,
                fromStatus, toStatus, remark, extra, attachmentIds, source,
                reasonType, reasonDetail, reasonSourceLogId));
    }

    private static OpMeta metaOf(OpMeta meta) {
        return meta == null ? OpMeta.empty() : meta;
    }

    private static String remarkOf(OpMeta meta) {
        return meta.remark() == null ? "" : meta.remark();
    }

    private static List<Long> attachmentsOf(OpMeta meta) {
        return meta.attachmentIds() == null ? List.of() : meta.attachmentIds();
    }

    private static Map<String, Object> single(String key, Object value) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(key, value);
        return map;
    }

    private String toJson(Map<String, Object> map) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(map);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("操作记录 extra 序列化失败", ex);
        }
    }

    private static int plannedMinutesOf(Slot slot) {
        return (int) Duration.between(slot.getStartTime(), slot.getEndTime()).toMinutes();
    }

    private static String formatTime(java.time.LocalTime time) {
        return time == null ? "" : time.format(HH_MM);
    }

    private static boolean hasText(String text) {
        return text != null && !text.isBlank();
    }

    private static String emptyIfNull(String text) {
        return text == null ? "" : text;
    }
}
