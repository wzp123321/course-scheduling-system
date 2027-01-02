package com.css.schedule.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.common.enums.LessonOriginType;
import com.css.common.enums.LessonStatus;
import com.css.common.enums.ScheduleChangeType;
import com.css.common.enums.ScheduleConflictReason;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.service.LessonQuery;
import com.css.schedule.dto.ScheduleChangeRequest;
import com.css.schedule.vo.ConflictOccupantVO;
import com.css.schedule.vo.ScheduleConflictVO;
import com.css.slot.entity.Slot;
import com.css.slot.mapper.SlotMapper;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.css.subject.service.SubjectService;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 排课只读计划器（tasks 4.1 / 详设 5.4）。
 *
 * <p>从原 {@code ScheduleService.save} 的逐条归一化、校验、冲突判断与可执行项计算抽取而来。
 * 原保存流程与助手预览都调用 {@link #plan}；计划阶段不写任何表、不写操作日志、不出账。
 * 冲突判断继续复用 {@link ScheduleConflictChecker} 与 {@link ScheduleConflictReason}，不新增规则。</p>
 */
@Component
public class SchedulePlanner {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("uuuu-MM-dd")
            .withResolverStyle(ResolverStyle.STRICT);

    private final SubjectService subjectService;
    private final SlotMapper slotMapper;
    private final LessonMapper lessonMapper;
    private final CourseMapper courseMapper;
    private final StudentMapper studentMapper;
    private final SubjectMapper subjectMapper;
    private final ScheduleConflictChecker conflictChecker;
    private final ScheduleEditablePolicy editablePolicy;

    public SchedulePlanner(SubjectService subjectService, SlotMapper slotMapper, LessonMapper lessonMapper,
                           CourseMapper courseMapper, StudentMapper studentMapper, SubjectMapper subjectMapper,
                           ScheduleConflictChecker conflictChecker, ScheduleEditablePolicy editablePolicy) {
        this.subjectService = subjectService;
        this.slotMapper = slotMapper;
        this.lessonMapper = lessonMapper;
        this.courseMapper = courseMapper;
        this.studentMapper = studentMapper;
        this.subjectMapper = subjectMapper;
        this.conflictChecker = conflictChecker;
        this.editablePolicy = editablePolicy;
    }

    /**
     * 生成排课计划（只读）。请求级/字段级校验失败抛既有 BizException；单条冲突写入 items/conflicts。
     */
    public SchedulePlan plan(Long teacherId, Long subjectId, YearMonth month, List<ScheduleChangeRequest> changes,
                             LocalDate today, YearMonth currentMonth) {
        if (changes == null) {
            throw BizException.param("changes", "changes 不能为空");
        }
        Subject subject = subjectService.getEnabledOrThrow(subjectId);
        if (month == null) {
            throw BizException.of(ErrorCode.DATE_FORMAT_INVALID, "月份格式非法，须为 YYYY-MM");
        }
        LocalDate day = today == null ? DateTimeUtil.today() : today;
        YearMonth cur = currentMonth == null ? YearMonth.from(day) : currentMonth;
        if (!editablePolicy.isMonthEditable(month, day)) {
            throw BizException.of(ErrorCode.SCHEDULE_READONLY, "排课月份超出可编辑范围");
        }

        validateChanges(changes, month, day);

        // ---- 只读快照 ----
        List<Slot> slotEntities = slotMapper.selectList(new LambdaQueryWrapper<Slot>()
                .eq(Slot::getTeacherId, teacherId)
                .orderByAsc(Slot::getSortOrder).orderByAsc(Slot::getId));
        Map<Long, Slot> slotById = new LinkedHashMap<>();
        for (Slot slot : slotEntities) {
            slotById.put(slot.getId(), slot);
        }
        Map<Long, Course> courseById = loadCourses(teacherId);
        Map<Long, Student> studentById = loadStudents(courseById.values());
        Map<Long, String> subjectNameById = loadSubjectNames();
        Map<Long, String> studentNameById = namesOf(studentById);

        List<Lesson> monthLessons = lessonMapper.selectList(LessonQuery.datedActive(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .ge(Lesson::getLessonDate, month.atDay(1))
                .le(Lesson::getLessonDate, month.atEndOfMonth())));
        Map<Long, Lesson> lessonById = new LinkedHashMap<>();
        ScheduleConflictChecker.ScheduleState state = new ScheduleConflictChecker.ScheduleState(slotEntities);
        for (Lesson lesson : monthLessons) {
            lessonById.put(lesson.getId(), lesson);
            state.addLesson(lesson, studentNameById.get(lesson.getStudentId()));
        }

        Map<Long, Course> poolCourse = new LinkedHashMap<>();
        for (Course course : courseById.values()) {
            if (Objects.equals(course.getSubjectId(), subject.getId()) && "ACTIVE".equals(course.getStatus())) {
                Student student = studentById.get(course.getStudentId());
                if (student != null && "ACTIVE".equals(student.getStatus())) {
                    poolCourse.put(student.getId(), course);
                }
            }
        }

        List<Lesson> deferredBefore = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStatus, LessonStatus.DEFERRED_PENDING.getCode())
                .orderByAsc(Lesson::getId));
        Map<Long, Lesson> deferredById = new LinkedHashMap<>();
        for (Lesson lesson : deferredBefore) {
            deferredById.put(lesson.getId(), lesson);
        }

        SchedulePlan plan = new SchedulePlan();
        plan.setTeacherId(teacherId);
        plan.setSubjectId(subject.getId());
        plan.setSubjectName(subject.getName());
        plan.setMonth(month);
        plan.setMonthText(MonthUtil.format(month));
        plan.setNormalizedChanges(new ArrayList<>(changes));
        plan.setCourseById(courseById);
        plan.setStudentById(studentById);
        plan.setStudentNameById(studentNameById);
        plan.setSubjectNameById(subjectNameById);
        plan.setSlotById(slotById);
        plan.setLessonById(lessonById);
        plan.setDeferredBefore(deferredBefore);
        // save 始终会为请求月份重算/生成账单；即使本次没有可执行项也属于“可能重算账单月份”。
        plan.getAffectedBillMonths().add(MonthUtil.format(month));

        Set<Long> usedLessonIds = new HashSet<>();
        Set<Long> usedOriginIds = new HashSet<>();
        for (int index = 0; index < changes.size(); index++) {
            ScheduleChangeRequest change = changes.get(index);
            ScheduleChangeType type = ScheduleChangeType.of(change.type());
            long syntheticId = -(index + 1L);
            switch (type) {
                case ADD -> planAdd(plan, change, poolCourse, slotById, studentNameById, state, syntheticId, day);
                case MOVE -> planMove(plan, change, subject.getId(), lessonById, courseById, slotById,
                        studentNameById, state, usedLessonIds, syntheticId, month, day);
                case REMOVE -> planRemove(plan, change, subject.getId(), lessonById, courseById, slotById,
                        studentNameById, state, usedLessonIds, month, day);
                case UPDATE -> planUpdate(plan, change, subject.getId(), lessonById, courseById, poolCourse,
                        slotById, studentNameById, state, usedLessonIds, syntheticId, month, day);
                case DEFER_MAKEUP -> planDeferredMakeup(plan, change, teacherId, subject.getId(), deferredById,
                        courseById, poolCourse, slotById, studentNameById, state, usedOriginIds, syntheticId);
                default -> throw new IllegalStateException("未知变更类型: " + type);
            }
        }
        for (SchedulePlanItem item : plan.getItems()) {
            if (item.getStudentId() != null) {
                plan.getAffectedStudentIds().add(item.getStudentId());
            }
        }
        return plan;
    }

    private void validateChanges(List<ScheduleChangeRequest> changes, YearMonth month, LocalDate day) {
        // ---- 请求级校验（失败整单拒绝）----
        Set<String> clientIds = new HashSet<>();
        for (ScheduleChangeRequest change : changes) {
            if (change == null || change.clientId() == null || change.clientId().isBlank()) {
                throw BizException.param("clientId", "clientId 不能为空");
            }
            if (!clientIds.add(change.clientId())) {
                throw BizException.param("clientId", "clientId 在请求内必须唯一: " + change.clientId());
            }
            ScheduleChangeType type;
            try {
                type = ScheduleChangeType.of(change.type());
            } catch (BizException ex) {
                throw BizException.param("type", "非法的变更类型: " + change.type());
            }
            validateRequiredFields(change, type);
            LocalDate targetDate = switch (type) {
                case ADD, DEFER_MAKEUP -> parseDate(change.date(), "date");
                case MOVE -> parseDate(change.toDate(), "toDate");
                case UPDATE -> change.date() == null ? null : parseDate(change.date(), "date");
                default -> null;
            };
            if (targetDate != null) {
                if (!YearMonth.from(targetDate).equals(month)) {
                    throw BizException.param("date", "变更目标日期必须落在请求月份 " + MonthUtil.format(month) + " 内");
                }
                if (!editablePolicy.isDateEditable(month, targetDate, day)) {
                    throw BizException.of(ErrorCode.SCHEDULE_READONLY, "该日期不在可编辑范围内");
                }
            }
        }
    }

    // ------------------------------------------------------------------ ADD

    private void planAdd(SchedulePlan plan, ScheduleChangeRequest change, Map<Long, Course> poolCourse,
                         Map<Long, Slot> slotById, Map<Long, String> studentNameById,
                         ScheduleConflictChecker.ScheduleState state, long syntheticId, LocalDate today) {
        LocalDate date = parseDate(change.date(), "date");
        if (!poolCourse.containsKey(change.studentId())) {
            addConflict(plan, change, conflict(change, null, date, change.slotId(), change.studentId(), null, null,
                    ScheduleConflictReason.STUDENT_NOT_AVAILABLE, null), studentNameById, "新增排课");
            return;
        }
        Slot slot = slotById.get(change.slotId());
        if (slot == null) {
            addConflict(plan, change, conflict(change, null, date, change.slotId(), change.studentId(), null, null,
                    ScheduleConflictReason.SLOT_NOT_FOUND, null), studentNameById, "新增排课");
            return;
        }
        ConflictOccupantVO occupied = conflictChecker.checkCellOccupied(state, date, slot.getId(), null).orElse(null);
        if (occupied != null) {
            addConflict(plan, change, conflict(change, null, date, slot.getId(), change.studentId(), null, null,
                    ScheduleConflictReason.CELL_OCCUPIED, occupied), studentNameById, "新增排课");
            return;
        }
        ConflictOccupantVO overlap = conflictChecker.checkStudentOverlap(
                state, change.studentId(), date, slot, null).orElse(null);
        if (overlap != null) {
            addConflict(plan, change, conflict(change, null, date, slot.getId(), change.studentId(), null, null,
                    ScheduleConflictReason.TIME_OVERLAP, overlap), studentNameById, "新增排课");
            return;
        }
        ConflictOccupantVO teacherOverlap = conflictChecker.checkTeacherOverlap(
                state, teacherId(plan), date, slot, null).orElse(null);
        if (teacherOverlap != null) {
            addConflict(plan, change, conflict(change, null, date, slot.getId(), change.studentId(), null, null,
                    ScheduleConflictReason.TEACHER_TIME_OVERLAP, teacherOverlap), studentNameById, "新增排课");
            return;
        }
        Course course = poolCourse.get(change.studentId());
        Lesson created = synthetic(teacherId(plan), syntheticId, course.getStudentId(), course.getId(), date, slot,
                null, LessonOriginType.NEW.getCode(), null);
        state.addLesson(created, studentNameById.get(created.getStudentId()));

        SchedulePlanItem item = baseItem(change, ScheduleChangeType.ADD);
        item.setExecutable(true);
        item.setDate(date);
        item.setStudentId(change.studentId());
        item.setStudentName(studentNameById.get(change.studentId()));
        item.setSlotId(slot.getId());
        item.setSlotName(slot.getName());
        item.setDescription("新增 " + safeName(studentNameById.get(change.studentId())) + " 于 " + date + " "
                + slot.getName());
        item.setNewCourse(course);
        item.setTargetSlot(slot);
        item.setTargetDate(date);
        plan.getItems().add(item);
    }

    // ------------------------------------------------------------------ MOVE

    private void planMove(SchedulePlan plan, ScheduleChangeRequest change, Long subjectId, Map<Long, Lesson> lessonById,
                          Map<Long, Course> courseById, Map<Long, Slot> slotById,
                          Map<Long, String> studentNameById, ScheduleConflictChecker.ScheduleState state,
                          Set<Long> usedLessonIds, long syntheticId, YearMonth month, LocalDate today) {
        ScheduleChangeType type = ScheduleChangeType.MOVE;
        if (!usedLessonIds.add(change.lessonId())) {
            addConflict(plan, change, conflict(change, change.lessonId(), null, change.toSlotId(), null,
                    change.lessonId(), null, ScheduleConflictReason.DUPLICATE_CHANGE, null), studentNameById, type.getLabel());
            return;
        }
        Lesson lesson = lessonById.get(change.lessonId());
        if (lesson == null) {
            addConflict(plan, change, conflict(change, change.lessonId(), null, change.toSlotId(), null,
                    change.lessonId(), null, ScheduleConflictReason.LESSON_NOT_FOUND, null), studentNameById, type.getLabel());
            return;
        }
        String mismatch = checkSourceLesson(lesson, subjectId, courseById, month, today);
        if (mismatch != null) {
            addConflict(plan, change, conflict(change, change.lessonId(), lesson.getLessonDate(), lesson.getSlotId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.of(mismatch), null),
                    studentNameById, type.getLabel());
            return;
        }
        LocalDate toDate = parseDate(change.toDate(), "toDate");
        Slot toSlot = slotById.get(change.toSlotId());
        if (toSlot == null) {
            addConflict(plan, change, conflict(change, change.lessonId(), toDate, change.toSlotId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.SLOT_NOT_FOUND, null),
                    studentNameById, type.getLabel());
            return;
        }
        if (toDate.equals(lesson.getLessonDate()) && Objects.equals(toSlot.getId(), lesson.getSlotId())) {
            addConflict(plan, change, conflict(change, change.lessonId(), toDate, toSlot.getId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.INVALID_CHANGE, null),
                    studentNameById, type.getLabel());
            return;
        }
        if (!YearMonth.from(toDate).equals(YearMonth.from(lesson.getLessonDate()))) {
            addConflict(plan, change, conflict(change, change.lessonId(), toDate, toSlot.getId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.CROSS_MONTH_NOT_ALLOWED, null),
                    studentNameById, type.getLabel());
            return;
        }
        ConflictOccupantVO occupied = conflictChecker.checkCellOccupied(state, toDate, toSlot.getId(),
                lesson.getId()).orElse(null);
        if (occupied != null) {
            addConflict(plan, change, conflict(change, change.lessonId(), toDate, toSlot.getId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.CELL_OCCUPIED, occupied),
                    studentNameById, type.getLabel());
            return;
        }
        ConflictOccupantVO overlap = conflictChecker.checkStudentOverlap(
                state, lesson.getStudentId(), toDate, toSlot, lesson.getId()).orElse(null);
        if (overlap != null) {
            addConflict(plan, change, conflict(change, change.lessonId(), toDate, toSlot.getId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.TIME_OVERLAP, overlap),
                    studentNameById, type.getLabel());
            return;
        }
        ConflictOccupantVO teacherOverlap = conflictChecker.checkTeacherOverlap(
                state, lesson.getTeacherId(), toDate, toSlot, lesson.getId()).orElse(null);
        if (teacherOverlap != null) {
            addConflict(plan, change, conflict(change, change.lessonId(), toDate, toSlot.getId(),
                    lesson.getStudentId(), lesson.getId(), null,
                    ScheduleConflictReason.TEACHER_TIME_OVERLAP, teacherOverlap),
                    studentNameById, type.getLabel());
            return;
        }
        state.removeLesson(lesson);
        state.addLesson(synthetic(lesson.getTeacherId(), syntheticId, lesson.getStudentId(), lesson.getCourseId(),
                toDate, toSlot, lesson.getBillId(), LessonOriginType.RESCHEDULE.getCode(), lesson.getId()),
                studentNameById.get(lesson.getStudentId()));

        SchedulePlanItem item = executableItem(change, type, lesson, studentNameById);
        item.setDate(toDate);
        item.setSlotId(toSlot.getId());
        item.setSlotName(toSlot.getName());
        item.setTargetSlot(toSlot);
        item.setTargetDate(toDate);
        item.setDescription("调课 " + safeName(studentNameById.get(lesson.getStudentId())) + "："
                + lesson.getLessonDate() + " " + lesson.getSlotName() + " → " + toDate + " " + toSlot.getName());
        plan.getItems().add(item);
    }

    // ------------------------------------------------------------------ REMOVE

    private void planRemove(SchedulePlan plan, ScheduleChangeRequest change, Long subjectId, Map<Long, Lesson> lessonById,
                            Map<Long, Course> courseById, Map<Long, Slot> slotById,
                            Map<Long, String> studentNameById, ScheduleConflictChecker.ScheduleState state,
                            Set<Long> usedLessonIds, YearMonth month, LocalDate today) {
        ScheduleChangeType type = ScheduleChangeType.REMOVE;
        if (!usedLessonIds.add(change.lessonId())) {
            addConflict(plan, change, conflict(change, change.lessonId(), null, null, null, change.lessonId(), null,
                    ScheduleConflictReason.DUPLICATE_CHANGE, null), studentNameById, type.getLabel());
            return;
        }
        Lesson lesson = lessonById.get(change.lessonId());
        if (lesson == null) {
            addConflict(plan, change, conflict(change, change.lessonId(), null, null, null, change.lessonId(), null,
                    ScheduleConflictReason.LESSON_NOT_FOUND, null), studentNameById, type.getLabel());
            return;
        }
        String mismatch = checkSourceLesson(lesson, subjectId, courseById, month, today);
        if (mismatch != null) {
            addConflict(plan, change, conflict(change, change.lessonId(), lesson.getLessonDate(), lesson.getSlotId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.of(mismatch), null),
                    studentNameById, type.getLabel());
            return;
        }
        if (lesson.getBillId() != null) {
            addConflict(plan, change, conflict(change, change.lessonId(), lesson.getLessonDate(), lesson.getSlotId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.BILLED_CANNOT_REMOVE, null),
                    studentNameById, type.getLabel());
            return;
        }
        state.removeLesson(lesson);
        SchedulePlanItem item = executableItem(change, type, lesson, studentNameById);
        item.setDescription("取消 " + safeName(studentNameById.get(lesson.getStudentId())) + " "
                + lesson.getLessonDate() + " " + lesson.getSlotName());
        plan.getItems().add(item);
    }

    // ------------------------------------------------------------------ UPDATE

    private void planUpdate(SchedulePlan plan, ScheduleChangeRequest change, Long subjectId, Map<Long, Lesson> lessonById,
                            Map<Long, Course> courseById, Map<Long, Course> poolCourse, Map<Long, Slot> slotById,
                            Map<Long, String> studentNameById, ScheduleConflictChecker.ScheduleState state,
                            Set<Long> usedLessonIds, long syntheticId, YearMonth month, LocalDate today) {
        ScheduleChangeType type = ScheduleChangeType.UPDATE;
        if (!usedLessonIds.add(change.lessonId())) {
            addConflict(plan, change, conflict(change, change.lessonId(), null, change.slotId(), null,
                    change.lessonId(), null, ScheduleConflictReason.DUPLICATE_CHANGE, null), studentNameById, type.getLabel());
            return;
        }
        Lesson lesson = lessonById.get(change.lessonId());
        if (lesson == null) {
            addConflict(plan, change, conflict(change, change.lessonId(), null, change.slotId(), null,
                    change.lessonId(), null, ScheduleConflictReason.LESSON_NOT_FOUND, null), studentNameById, type.getLabel());
            return;
        }
        String mismatch = checkSourceLesson(lesson, subjectId, courseById, month, today);
        if (mismatch != null) {
            addConflict(plan, change, conflict(change, change.lessonId(), lesson.getLessonDate(), lesson.getSlotId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.of(mismatch), null),
                    studentNameById, type.getLabel());
            return;
        }

        boolean studentChanged = change.studentId() != null && !Objects.equals(change.studentId(), lesson.getStudentId());
        LocalDate targetDate = change.date() == null ? lesson.getLessonDate() : parseDate(change.date(), "date");
        Long targetSlotId = change.slotId() == null ? lesson.getSlotId() : change.slotId();
        Slot targetSlot;
        if (change.slotId() != null) {
            targetSlot = slotById.get(change.slotId());
        } else {
            targetSlot = slotById.get(lesson.getSlotId());
            if (targetSlot == null) {
                targetSlot = slotFromSnapshot(lesson);
            }
        }
        if (targetSlot == null) {
            addConflict(plan, change, conflict(change, change.lessonId(), targetDate, targetSlotId, lesson.getStudentId(),
                    lesson.getId(), null, ScheduleConflictReason.SLOT_NOT_FOUND, null), studentNameById, type.getLabel());
            return;
        }
        if (!studentChanged && targetDate.equals(lesson.getLessonDate())
                && Objects.equals(targetSlotId, lesson.getSlotId())) {
            addConflict(plan, change, conflict(change, change.lessonId(), targetDate, targetSlotId,
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.INVALID_CHANGE, null),
                    studentNameById, type.getLabel());
            return;
        }

        if (studentChanged) {
            applyStudentChanged(plan, change, lesson, targetDate, targetSlotId, targetSlot, poolCourse, state,
                    syntheticId, studentNameById);
        } else {
            applyLessonUpdate(plan, change, lesson, targetDate, targetSlotId, targetSlot, state, syntheticId,
                    studentNameById);
        }
    }

    private void applyStudentChanged(SchedulePlan plan, ScheduleChangeRequest change, Lesson lesson,
                                     LocalDate targetDate, Long targetSlotId, Slot targetSlot,
                                     Map<Long, Course> poolCourse, ScheduleConflictChecker.ScheduleState state,
                                     long syntheticId, Map<Long, String> studentNameById) {
        ScheduleChangeType type = ScheduleChangeType.UPDATE;
        if (lesson.getBillId() != null) {
            addConflict(plan, change, conflict(change, change.lessonId(), targetDate, targetSlotId,
                    change.studentId(), lesson.getId(), null,
                    ScheduleConflictReason.BILLED_CANNOT_CHANGE_STUDENT, null), studentNameById, type.getLabel());
            return;
        }
        if (!poolCourse.containsKey(change.studentId())) {
            addConflict(plan, change, conflict(change, change.lessonId(), targetDate, targetSlotId,
                    change.studentId(), lesson.getId(), null,
                    ScheduleConflictReason.STUDENT_NOT_AVAILABLE, null), studentNameById, type.getLabel());
            return;
        }
        if (rejectUpdateConflicts(plan, change, type, change.studentId(), lesson.getTeacherId(), lesson.getId(),
                targetDate, targetSlotId, targetSlot, state, studentNameById)) {
            return;
        }
        Course newCourse = poolCourse.get(change.studentId());
        state.removeLesson(lesson);
        state.addLesson(synthetic(lesson.getTeacherId(), syntheticId, change.studentId(), newCourse.getId(),
                targetDate, targetSlot, lesson.getBillId(), LessonOriginType.NEW.getCode(), null),
                studentNameById.get(change.studentId()));

        SchedulePlanItem item = executableItem(change, type, lesson, studentNameById);
        item.setStudentChanged(true);
        item.setStudentId(change.studentId());
        item.setStudentName(studentNameById.get(change.studentId()));
        item.setDate(targetDate);
        item.setSlotId(targetSlot.getId());
        item.setSlotName(targetSlot.getName());
        item.setNewCourse(newCourse);
        item.setTargetSlot(targetSlot);
        item.setTargetDate(targetDate);
        item.setDescription("更换学生 " + safeName(studentNameById.get(lesson.getStudentId())) + " → "
                + safeName(studentNameById.get(change.studentId())) + "，于 " + targetDate + " " + targetSlot.getName());
        plan.getItems().add(item);
    }

    private void applyLessonUpdate(SchedulePlan plan, ScheduleChangeRequest change, Lesson lesson,
                                   LocalDate targetDate, Long targetSlotId, Slot targetSlot,
                                   ScheduleConflictChecker.ScheduleState state, long syntheticId,
                                   Map<Long, String> studentNameById) {
        ScheduleChangeType type = ScheduleChangeType.UPDATE;
        if (rejectUpdateConflicts(plan, change, type, lesson.getStudentId(), lesson.getTeacherId(), lesson.getId(),
                targetDate, targetSlotId, targetSlot, state, studentNameById)) {
            return;
        }
        state.removeLesson(lesson);
        state.addLesson(synthetic(lesson.getTeacherId(), syntheticId, lesson.getStudentId(), lesson.getCourseId(),
                targetDate, targetSlot, lesson.getBillId(), LessonOriginType.RESCHEDULE.getCode(), lesson.getId()),
                studentNameById.get(lesson.getStudentId()));

        SchedulePlanItem item = executableItem(change, type, lesson, studentNameById);
        item.setDate(targetDate);
        item.setSlotId(targetSlot.getId());
        item.setSlotName(targetSlot.getName());
        item.setTargetSlot(targetSlot);
        item.setTargetDate(targetDate);
        item.setDescription("修改课次 " + safeName(studentNameById.get(lesson.getStudentId())) + "："
                + lesson.getLessonDate() + " " + lesson.getSlotName() + " → " + targetDate + " " + targetSlot.getName());
        plan.getItems().add(item);
    }

    private boolean rejectUpdateConflicts(SchedulePlan plan, ScheduleChangeRequest change, ScheduleChangeType type,
                                          Long studentId, Long teacherId, Long excludeLessonId, LocalDate targetDate,
                                          Long targetSlotId, Slot targetSlot,
                                          ScheduleConflictChecker.ScheduleState state,
                                          Map<Long, String> studentNameById) {
        ConflictOccupantVO occupied = conflictChecker.checkCellOccupied(
                state, targetDate, targetSlotId, excludeLessonId).orElse(null);
        if (occupied != null) {
            addConflict(plan, change, conflict(change, change.lessonId(), targetDate, targetSlotId, studentId,
                    excludeLessonId, null, ScheduleConflictReason.CELL_OCCUPIED, occupied),
                    studentNameById, type.getLabel());
            return true;
        }
        ConflictOccupantVO overlap = conflictChecker.checkStudentOverlap(
                state, studentId, targetDate, targetSlot, excludeLessonId).orElse(null);
        if (overlap != null) {
            addConflict(plan, change, conflict(change, change.lessonId(), targetDate, targetSlotId, studentId,
                    excludeLessonId, null, ScheduleConflictReason.TIME_OVERLAP, overlap),
                    studentNameById, type.getLabel());
            return true;
        }
        ConflictOccupantVO teacherOverlap = conflictChecker.checkTeacherOverlap(
                state, teacherId, targetDate, targetSlot, excludeLessonId).orElse(null);
        if (teacherOverlap != null) {
            addConflict(plan, change, conflict(change, change.lessonId(), targetDate, targetSlotId, studentId,
                    excludeLessonId, null, ScheduleConflictReason.TEACHER_TIME_OVERLAP, teacherOverlap),
                    studentNameById, type.getLabel());
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ DEFER_MAKEUP

    private void planDeferredMakeup(SchedulePlan plan, ScheduleChangeRequest change, Long teacherId, Long subjectId,
                                    Map<Long, Lesson> deferredById, Map<Long, Course> courseById,
                                    Map<Long, Course> poolCourse, Map<Long, Slot> slotById,
                                    Map<Long, String> studentNameById, ScheduleConflictChecker.ScheduleState state,
                                    Set<Long> usedOriginIds, long syntheticId) {
        ScheduleChangeType type = ScheduleChangeType.DEFER_MAKEUP;
        LocalDate date = parseDate(change.date(), "date");
        if (!usedOriginIds.add(change.originLessonId())) {
            addConflict(plan, change, conflict(change, null, date, change.slotId(), null, null,
                    change.originLessonId(), ScheduleConflictReason.DUPLICATE_CHANGE, null),
                    studentNameById, type.getLabel());
            return;
        }
        Lesson origin = deferredById.get(change.originLessonId());
        if (origin == null) {
            Lesson loaded = lessonMapper.selectById(change.originLessonId());
            if (loaded != null && Objects.equals(loaded.getTeacherId(), teacherId)) {
                origin = loaded;
            }
        }
        if (origin == null) {
            addConflict(plan, change, conflict(change, null, date, change.slotId(), null, null,
                    change.originLessonId(), ScheduleConflictReason.LESSON_NOT_FOUND, null),
                    studentNameById, type.getLabel());
            return;
        }
        if (!LessonStatus.DEFERRED_PENDING.getCode().equals(origin.getStatus())) {
            addConflict(plan, change, conflict(change, null, date, change.slotId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.DEFERRED_NOT_PENDING, null),
                    studentNameById, type.getLabel());
            return;
        }
        Course originCourse = courseById.get(origin.getCourseId());
        Long subjectOfOrigin = originCourse == null ? null : originCourse.getSubjectId();
        if (!Objects.equals(subjectOfOrigin, subjectId)) {
            addConflict(plan, change, conflict(change, null, date, change.slotId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.SUBJECT_MISMATCH, null), studentNameById, type.getLabel());
            return;
        }
        Course activeCourse = poolCourse.get(origin.getStudentId());
        if (activeCourse == null) {
            addConflict(plan, change, conflict(change, null, date, change.slotId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.STUDENT_NOT_AVAILABLE, null),
                    studentNameById, type.getLabel());
            return;
        }
        Slot slot = slotById.get(change.slotId());
        if (slot == null) {
            addConflict(plan, change, conflict(change, null, date, change.slotId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.SLOT_NOT_FOUND, null), studentNameById, type.getLabel());
            return;
        }
        ConflictOccupantVO occupied = conflictChecker.checkCellOccupied(state, date, slot.getId(), null).orElse(null);
        if (occupied != null) {
            addConflict(plan, change, conflict(change, null, date, slot.getId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.CELL_OCCUPIED, occupied), studentNameById, type.getLabel());
            return;
        }
        ConflictOccupantVO overlap = conflictChecker.checkStudentOverlap(
                state, origin.getStudentId(), date, slot, null).orElse(null);
        if (overlap != null) {
            addConflict(plan, change, conflict(change, null, date, slot.getId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.TIME_OVERLAP, overlap), studentNameById, type.getLabel());
            return;
        }
        ConflictOccupantVO teacherOverlap = conflictChecker.checkTeacherOverlap(
                state, teacherId, date, slot, null).orElse(null);
        if (teacherOverlap != null) {
            addConflict(plan, change, conflict(change, null, date, slot.getId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.TEACHER_TIME_OVERLAP, teacherOverlap),
                    studentNameById, type.getLabel());
            return;
        }
        state.addLesson(synthetic(teacherId, syntheticId, origin.getStudentId(), activeCourse.getId(), date, slot,
                origin.getBillId(), LessonOriginType.MAKEUP.getCode(), origin.getId()),
                studentNameById.get(origin.getStudentId()));

        SchedulePlanItem item = baseItem(change, type);
        item.setExecutable(true);
        item.setOriginLessonId(origin.getId());
        item.setStudentId(origin.getStudentId());
        item.setStudentName(studentNameById.get(origin.getStudentId()));
        item.setDate(date);
        item.setSlotId(slot.getId());
        item.setSlotName(slot.getName());
        item.setOrigin(origin);
        item.setNewCourse(activeCourse);
        item.setTargetSlot(slot);
        item.setTargetDate(date);
        item.setDescription("顺延补课 " + safeName(studentNameById.get(origin.getStudentId())) + " 于 " + date + " "
                + slot.getName());
        plan.getItems().add(item);
    }

    // ------------------------------------------------------------------ 辅助

    private Long teacherId(SchedulePlan plan) {
        return plan.getTeacherId();
    }

    private static SchedulePlanItem baseItem(ScheduleChangeRequest change, ScheduleChangeType type) {
        SchedulePlanItem item = new SchedulePlanItem();
        item.setClientId(change.clientId());
        item.setType(type.getCode());
        item.setTypeLabel(type.getLabel());
        return item;
    }

    private static SchedulePlanItem executableItem(ScheduleChangeRequest change, ScheduleChangeType type,
                                                   Lesson lesson, Map<Long, String> studentNameById) {
        SchedulePlanItem item = baseItem(change, type);
        item.setExecutable(true);
        item.setLessonId(lesson.getId());
        item.setStudentId(lesson.getStudentId());
        item.setStudentName(studentNameById.get(lesson.getStudentId()));
        item.setFromDate(lesson.getLessonDate());
        item.setFromSlotId(lesson.getSlotId());
        item.setFromSlotName(lesson.getSlotName());
        item.setLesson(lesson);
        return item;
    }

    /** 冲突统一写入 conflicts，并生成一条不可执行的预览项（保证 items 与请求顺序一一对应）。 */
    private void addConflict(SchedulePlan plan, ScheduleChangeRequest change, ScheduleConflictVO c,
                             Map<Long, String> studentNameById, String typeLabel) {
        plan.getConflicts().add(c);
        SchedulePlanItem item = new SchedulePlanItem();
        item.setClientId(change.clientId());
        item.setType(c.type());
        item.setTypeLabel(typeLabel);
        item.setExecutable(false);
        item.setReason(c.reason());
        item.setReasonLabel(c.reasonLabel());
        item.setOccupant(c.occupant());
        item.setLessonId(c.lessonId());
        item.setOriginLessonId(c.originLessonId());
        item.setStudentId(c.studentId());
        if (c.studentId() != null) {
            item.setStudentName(studentNameById.get(c.studentId()));
        }
        item.setDate(c.date());
        item.setSlotId(c.slotId());
        Slot slot = c.slotId() == null ? null : plan.getSlotById().get(c.slotId());
        item.setSlotName(slot == null ? null : slot.getName());
        item.setDescription(typeLabel + "（" + c.reasonLabel() + "）");
        plan.getItems().add(item);
    }

    /** MOVE/REMOVE/UPDATE 源课次校验：学科一致、状态可动、源日期可编辑；返回冲突 reason code 或 null。 */
    private String checkSourceLesson(Lesson lesson, Long subjectId, Map<Long, Course> courseById,
                                     YearMonth month, LocalDate today) {
        Course course = courseById.get(lesson.getCourseId());
        Long subjectOfLesson = course == null ? null : course.getSubjectId();
        if (!Objects.equals(subjectOfLesson, subjectId)) {
            return ScheduleConflictReason.SUBJECT_MISMATCH.getCode();
        }
        if (!editablePolicy.isDateEditable(month, lesson.getLessonDate(), today)) {
            return ScheduleConflictReason.LESSON_DATE_READONLY.getCode();
        }
        if (!LessonStatus.PENDING.getCode().equals(lesson.getStatus())
                || Boolean.TRUE.equals(lesson.getPausedPending())) {
            return ScheduleConflictReason.LESSON_NOT_MOVABLE.getCode();
        }
        return null;
    }

    private void validateRequiredFields(ScheduleChangeRequest change, ScheduleChangeType type) {
        switch (type) {
            case ADD -> {
                require(change.studentId() != null, "studentId", "ADD 需提供 studentId");
                require(change.date() != null, "date", "ADD 需提供 date");
                require(change.slotId() != null, "slotId", "ADD 需提供 slotId");
            }
            case MOVE -> {
                require(change.lessonId() != null, "lessonId", "MOVE 需提供 lessonId");
                require(change.toDate() != null, "toDate", "MOVE 需提供 toDate");
                require(change.toSlotId() != null, "toSlotId", "MOVE 需提供 toSlotId");
            }
            case REMOVE -> require(change.lessonId() != null, "lessonId", "REMOVE 需提供 lessonId");
            case DEFER_MAKEUP -> {
                require(change.originLessonId() != null, "originLessonId", "DEFER_MAKEUP 需提供 originLessonId");
                require(change.date() != null, "date", "DEFER_MAKEUP 需提供 date");
                require(change.slotId() != null, "slotId", "DEFER_MAKEUP 需提供 slotId");
            }
            case UPDATE -> {
                require(change.lessonId() != null, "lessonId", "UPDATE 需提供 lessonId");
                require(change.studentId() != null || change.date() != null || change.slotId() != null,
                        "studentId/date/slotId", "UPDATE 至少提供 studentId/date/slotId 之一");
            }
            default -> throw new IllegalStateException("未知变更类型: " + type);
        }
    }

    private static void require(boolean ok, String field, String message) {
        if (!ok) {
            throw BizException.param(field, message);
        }
    }

    private static LocalDate parseDate(String text, String field) {
        if (text == null || text.isBlank()) {
            throw BizException.param(field, "日期不能为空");
        }
        try {
            return LocalDate.parse(text, DATE_FORMATTER);
        } catch (DateTimeParseException ex) {
            throw BizException.of(ErrorCode.DATE_FORMAT_INVALID, "日期格式非法，须为 YYYY-MM-DD");
        }
    }

    private static ScheduleConflictVO conflict(ScheduleChangeRequest change, Long lessonId, LocalDate date,
                                                Long slotId, Long studentId, Long primaryLessonId,
                                                Long originLessonId, ScheduleConflictReason reason,
                                                ConflictOccupantVO occupant) {
        String type = null;
        try {
            type = ScheduleChangeType.of(change.type()).getCode();
        } catch (RuntimeException ignored) {
            // 请求级已校验 type，此处兜底
        }
        return new ScheduleConflictVO(change.clientId(), type,
                primaryLessonId != null ? primaryLessonId : lessonId,
                originLessonId, date, slotId, studentId,
                reason.getCode(), reason.getLabel(), occupant);
    }

    /** 以原课次时段快照构造临时 Slot（模板已删除时的回退，不落库）。 */
    private static Slot slotFromSnapshot(Lesson lesson) {
        Slot slot = new Slot();
        slot.setId(lesson.getSlotId());
        slot.setTeacherId(lesson.getTeacherId());
        slot.setName(lesson.getSlotName());
        slot.setStartTime(lesson.getSlotStart());
        slot.setEndTime(lesson.getSlotEnd());
        return slot;
    }

    /** 构造用于内存冲突校验的临时课次（id 为负数，绝不落库）。 */
    private static Lesson synthetic(Long teacherId, long syntheticId, Long studentId, Long courseId,
                                    LocalDate date, Slot slot, Long billId, String originType, Long originLessonId) {
        Lesson lesson = new Lesson();
        lesson.setId(syntheticId);
        lesson.setTeacherId(teacherId);
        lesson.setStudentId(studentId);
        lesson.setCourseId(courseId);
        lesson.setLessonDate(date);
        lesson.setSlotId(slot.getId());
        lesson.setSlotName(slot.getName());
        lesson.setSlotStart(slot.getStartTime());
        lesson.setSlotEnd(slot.getEndTime());
        lesson.setPlannedMinutes(slot.getStartTime() != null && slot.getEndTime() != null
                ? (int) java.time.Duration.between(slot.getStartTime(), slot.getEndTime()).toMinutes() : 0);
        lesson.setActualMinutes(null);
        lesson.setShortMinutes(0);
        lesson.setStatus(LessonStatus.PENDING.getCode());
        lesson.setBillId(billId);
        lesson.setOriginType(originType);
        lesson.setOriginLessonId(originLessonId);
        lesson.setPausedPending(false);
        lesson.setDeductionState(null);
        lesson.setDeductionAmount(0);
        lesson.setBelongMonth(MonthUtil.format(YearMonth.from(date)));
        lesson.setRemark("");
        return lesson;
    }

    private static String safeName(String name) {
        return name == null ? "未知学生" : name;
    }

    private Map<Long, Course> loadCourses(Long teacherId) {
        List<Course> courses = courseMapper.selectList(new LambdaQueryWrapper<Course>()
                .eq(Course::getTeacherId, teacherId));
        Map<Long, Course> map = new LinkedHashMap<>();
        for (Course course : courses) {
            map.put(course.getId(), course);
        }
        return map;
    }

    private Map<Long, Student> loadStudents(Collection<Course> courses) {
        Set<Long> ids = new HashSet<>();
        for (Course course : courses) {
            ids.add(course.getStudentId());
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<Student> students = studentMapper.selectBatchIds(ids);
        Map<Long, Student> map = new LinkedHashMap<>();
        for (Student student : students) {
            map.put(student.getId(), student);
        }
        return map;
    }

    private Map<Long, String> namesOf(Map<Long, Student> studentById) {
        Map<Long, String> map = new HashMap<>();
        studentById.forEach((id, student) -> map.put(id, student.getName()));
        return map;
    }

    private Map<Long, String> loadSubjectNames() {
        List<Subject> subjects = subjectMapper.selectList(new LambdaQueryWrapper<>());
        Map<Long, String> map = new HashMap<>();
        for (Subject subject : subjects) {
            map.put(subject.getId(), subject.getName());
        }
        return map;
    }
}
