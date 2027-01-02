package com.css.schedule.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.billing.service.BillingService;
import com.css.billing.vo.BillGenerateEntryVO;
import com.css.common.enums.DeferredOutcome;
import com.css.common.enums.LessonOriginType;
import com.css.common.enums.LessonStatusView;
import com.css.common.enums.ScheduleChangeType;
import com.css.common.enums.ScheduleConflictReason;
import com.css.common.enums.SourceClient;
import com.css.common.log.dto.OpMeta;
import com.css.common.lock.TeacherWriteLock;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.service.LessonQuery;
import com.css.lesson.service.LessonStateService;
import com.css.schedule.dto.ScheduleChangeRequest;
import com.css.schedule.dto.ScheduleSaveRequest;
import com.css.schedule.vo.ConflictOccupantVO;
import com.css.schedule.vo.DeferredCardVO;
import com.css.schedule.vo.DeferredSummaryItemVO;
import com.css.schedule.vo.DeferredSummaryVO;
import com.css.schedule.vo.GridLessonVO;
import com.css.schedule.vo.GridSubjectVO;
import com.css.schedule.vo.PoolStudentVO;
import com.css.schedule.vo.SavedChangeVO;
import com.css.schedule.vo.ScheduleCellVO;
import com.css.schedule.vo.ScheduleConflictVO;
import com.css.schedule.vo.ScheduleDayVO;
import com.css.schedule.vo.ScheduleGridVO;
import com.css.schedule.vo.ScheduleSaveResultVO;
import com.css.slot.entity.Slot;
import com.css.slot.mapper.SlotMapper;
import com.css.slot.vo.SlotVO;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.css.common.dict.DictService;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.css.subject.service.SubjectService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 排课查询与保存编排（tasks 6.1–6.3 / backend-design §3.6 / §5.3）。
 * <p>写方法单事务：请求级校验失败整体回滚；单条冲突只跳过该条，其余变更与账单生成照常提交（D6 部分成功）。
 * 冲突增量参与后续校验；课次流转全部经 {@link LessonStateService}，出账经 {@link BillingService}。</p>
 */
@Service
public class ScheduleService {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("uuuu-MM-dd")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final String[] WEEKDAY_LABELS = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    private final SubjectService subjectService;
    private final SubjectMapper subjectMapper;
    private final SlotMapper slotMapper;
    private final LessonMapper lessonMapper;
    private final CourseMapper courseMapper;
    private final StudentMapper studentMapper;
    private final StudentPriceMapper studentPriceMapper;
    private final LessonStateService lessonStateService;
    private final BillingService billingService;
    private final ScheduleConflictChecker conflictChecker;
    private final TeacherWriteLock teacherWriteLock;
    private final SchedulePlanner schedulePlanner;
    private final DictService dictService;
    private final ScheduleEditablePolicy editablePolicy;

    public ScheduleService(SubjectService subjectService, SubjectMapper subjectMapper, SlotMapper slotMapper,
                           LessonMapper lessonMapper, CourseMapper courseMapper, StudentMapper studentMapper,
                           StudentPriceMapper studentPriceMapper, LessonStateService lessonStateService,
                           BillingService billingService, ScheduleConflictChecker conflictChecker,
                           TeacherWriteLock teacherWriteLock, SchedulePlanner schedulePlanner,
                           DictService dictService, ScheduleEditablePolicy editablePolicy) {
        this.subjectService = subjectService;
        this.subjectMapper = subjectMapper;
        this.slotMapper = slotMapper;
        this.lessonMapper = lessonMapper;
        this.courseMapper = courseMapper;
        this.studentMapper = studentMapper;
        this.studentPriceMapper = studentPriceMapper;
        this.lessonStateService = lessonStateService;
        this.billingService = billingService;
        this.conflictChecker = conflictChecker;
        this.teacherWriteLock = teacherWriteLock;
        this.schedulePlanner = schedulePlanner;
        this.dictService = dictService;
        this.editablePolicy = editablePolicy;
    }

    // ================================================================== 查询

    /** 排课网格数据（api-contract §8.1 / backend-design §3.6 getGrid）。 */
    public ScheduleGridVO getGrid(Long teacherId, Long subjectId, String monthText) {
        Subject subject = subjectService.getEnabledOrThrow(subjectId);
        YearMonth month = MonthUtil.parse(monthText);
        LocalDate today = DateTimeUtil.today();
        YearMonth cur = YearMonth.from(today);
        ScheduleEditablePolicy.EditableRange editableRange = editablePolicy.monthRange(month, today);
        boolean editable = editableRange != null;
        LocalDate editableFrom = editable ? editableRange.from() : null;
        LocalDate editableTo = editable ? editableRange.to() : null;

        List<Slot> slotEntities = slotMapper.selectList(new LambdaQueryWrapper<Slot>()
                .eq(Slot::getTeacherId, teacherId)
                .orderByAsc(Slot::getSortOrder).orderByAsc(Slot::getId));
        List<SlotVO> slots = slotEntities.stream().map(this::toSlotVO).toList();

        Map<Long, Course> courseById = loadCourses(teacherId);
        Map<Long, Student> studentById = loadStudents(courseById.values());
        Map<Long, String> subjectNameById = loadSubjectNames();
        Map<Long, String> studentNameById = namesOf(studentById);

        // 当月有日期活课次（全学科），按 (date, slotId) 占格；同格多条取 id 最大者
        List<Lesson> monthLessons = lessonMapper.selectList(LessonQuery.datedActive(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .ge(Lesson::getLessonDate, month.atDay(1))
                .le(Lesson::getLessonDate, month.atEndOfMonth())));
        Map<ScheduleConflictChecker.CellKey, Lesson> cellLesson = new LinkedHashMap<>();
        for (Lesson lesson : monthLessons) {
            if (lesson.getLessonDate() == null || lesson.getSlotId() == null) {
                continue;
            }
            ScheduleConflictChecker.CellKey key = new ScheduleConflictChecker.CellKey(
                    lesson.getLessonDate(), lesson.getSlotId());
            Lesson prev = cellLesson.get(key);
            if (prev == null || (lesson.getId() != null
                    && (prev.getId() == null || lesson.getId() > prev.getId()))) {
                cellLesson.put(key, lesson);
            }
        }

        List<ScheduleDayVO> days = new ArrayList<>();
        for (int d = 1; d <= month.lengthOfMonth(); d++) {
            LocalDate date = month.atDay(d);
            int weekday = date.getDayOfWeek().getValue();
            boolean dayEditable = editable && editableFrom != null && editableTo != null
                    && !date.isBefore(editableFrom) && !date.isAfter(editableTo);
            List<ScheduleCellVO> cells = new ArrayList<>();
            for (Slot slot : slotEntities) {
                Lesson lesson = cellLesson.get(new ScheduleConflictChecker.CellKey(date, slot.getId()));
                cells.add(new ScheduleCellVO(slot.getId(), lesson == null ? null : toGridLesson(
                        lesson, studentNameById, courseById, subjectNameById)));
            }
            days.add(new ScheduleDayVO(date, d, weekday, WEEKDAY_LABELS[weekday - 1], dayEditable, cells));
        }

        // 学生池：当前教师 + 该学科 ACTIVE 课程 + 学生 ACTIVE + 当前单价
        Map<Long, Course> poolCourse = new LinkedHashMap<>();
        for (Course course : courseById.values()) {
            if (Objects.equals(course.getSubjectId(), subjectId)
                    && "ACTIVE".equals(course.getStatus())) {
                Student student = studentById.get(course.getStudentId());
                if (student != null && "ACTIVE".equals(student.getStatus())) {
                    poolCourse.put(student.getId(), course);
                }
            }
        }
        Map<Long, Integer> priceByStudent = loadPrices(poolCourse.keySet(), subjectId);
        Map<String, String> gradeLabels = dictService.gradeLabels();
        List<PoolStudentVO> students = new ArrayList<>();
        for (Map.Entry<Long, Course> entry : poolCourse.entrySet()) {
            Student student = studentById.get(entry.getKey());
            students.add(new PoolStudentVO(student.getId(), student.getName(),
                    student.getGradeCode(), gradeLabels.getOrDefault(student.getGradeCode(), student.getGradeCode()),
                    priceByStudent.get(student.getId())));
        }
        students.sort((a, b) -> Long.compare(a.id(), b.id()));

        // 顺延待补区：全部 DEFERRED_PENDING（不分学科，id ASC）
        List<Lesson> deferredLessons = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStatus, com.css.common.enums.LessonStatus.DEFERRED_PENDING.getCode())
                .orderByAsc(Lesson::getId));
        List<DeferredCardVO> deferred = new ArrayList<>();
        for (Lesson lesson : deferredLessons) {
            Course course = courseById.get(lesson.getCourseId());
            Student student = studentById.get(lesson.getStudentId());
            Long subjectIdOfLesson = course == null ? null : course.getSubjectId();
            deferred.add(new DeferredCardVO(
                    lesson.getId(), lesson.getStudentId(),
                    student == null ? null : student.getName(),
                    subjectIdOfLesson, subjectIdOfLesson == null ? null : subjectNameById.get(subjectIdOfLesson),
                    lesson.getBelongMonth(), lesson.getPlannedMinutes(), lesson.getSlotName(), lesson.getCreatedAt()));
        }

        return new ScheduleGridVO(
                MonthUtil.format(month), today, editable, editableFrom, editableTo,
                new GridSubjectVO(subject.getId(), subject.getName()),
                slots, days, students, deferred, deferred.size());
    }

    // ================================================================== 保存编排

    /** 排课可编辑范围（§4.1 唯一实现）。 */
    public boolean isDateEditable(YearMonth month, LocalDate date, LocalDate today) {
        return editablePolicy.isDateEditable(month, date, today);
    }

    /**
     * 排课保存（tasks 4.1 重构）：锁内重新 plan（只读），再按原顺序对可执行项调用原写/状态步骤，
     * 随后出账并组装顺延汇总；原 API 返回结构、部分成功语义、操作日志内容保持不变。
     */
    @Transactional(rollbackFor = Exception.class)
    public ScheduleSaveResultVO save(Long teacherId, SourceClient source, ScheduleSaveRequest req) {
        teacherWriteLock.lock(teacherId);
        if (req == null || req.changes() == null) {
            throw BizException.param("changes", "changes 不能为空");
        }
        Subject subject = subjectService.getEnabledOrThrow(req.subjectId());
        YearMonth month = MonthUtil.parse(req.month());
        LocalDate today = DateTimeUtil.today();
        YearMonth cur = YearMonth.from(today);
        if (!editablePolicy.isMonthEditable(month, today)) {
            throw BizException.of(ErrorCode.SCHEDULE_READONLY, "排课月份超出可编辑范围");
        }

        // 锁内重算计划：以当前数据库状态做归一化/冲突/可执行项判断，再应用，避免直接写业务表。
        SchedulePlan plan = schedulePlanner.plan(teacherId, subject.getId(), month, req.changes(), today, cur);

        List<SavedChangeVO> saved = new ArrayList<>();
        Map<String, SavedChangeVO> savedByClientId = new LinkedHashMap<>();
        for (SchedulePlanItem item : plan.getItems()) {
            if (!item.isExecutable()) {
                continue;
            }
            SavedChangeVO sc = applyPlanItem(teacherId, source, item);
            saved.add(sc);
            savedByClientId.put(sc.clientId(), sc);
        }
        List<ScheduleConflictVO> conflicts = new ArrayList<>(plan.getConflicts());

        // ---- 保存后出账/重算 ----
        List<BillGenerateEntryVO> bills = billingService.generateForMonth(teacherId, month).bills();

        // ---- 顺延汇总（保留原含义：保存前待排、本次成功补课、保存后仍待排）----
        Long leftRaw = lessonMapper.selectCount(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStatus, com.css.common.enums.LessonStatus.DEFERRED_PENDING.getCode()));
        int leftCount = leftRaw == null ? 0 : leftRaw.intValue();
        List<DeferredSummaryItemVO> summaryItems = new ArrayList<>();
        int placedCount = 0;
        for (Lesson origin : plan.getDeferredBefore()) {
            Long originId = origin.getId();
            Course course = plan.getCourseById().get(origin.getCourseId());
            Student student = plan.getStudentById().get(origin.getStudentId());
            Long subjectIdOfLesson = course == null ? null : course.getSubjectId();
            String studentName = student == null ? null : student.getName();
            String subjectName = subjectIdOfLesson == null ? null : plan.getSubjectNameById().get(subjectIdOfLesson);

            String outcome;
            String reason = null;
            String reasonLabel = null;
            Long newLessonId = null;
            LocalDate date = null;
            Long slotId = null;
            SchedulePlanItem placedItem = null;
            for (SchedulePlanItem item : plan.getItems()) {
                if (item.isExecutable() && ScheduleChangeType.DEFER_MAKEUP.getCode().equals(item.getType())
                        && Objects.equals(item.getOriginLessonId(), originId)) {
                    placedItem = item;
                    break;
                }
            }
            if (placedItem != null) {
                outcome = DeferredOutcome.PLACED.getCode();
                SavedChangeVO sc = savedByClientId.get(placedItem.getClientId());
                // DEFER_MAKEUP 的 SavedChangeVO.lessonId 即新生成的待上课课次（newLessonId 仅调课/换学生使用）。
                newLessonId = sc == null ? null : sc.lessonId();
                date = placedItem.getTargetDate();
                slotId = placedItem.getTargetSlot() == null ? null : placedItem.getTargetSlot().getId();
                placedCount++;
            } else {
                ScheduleConflictVO originConflict = null;
                for (ScheduleConflictVO conflict : conflicts) {
                    if (Objects.equals(conflict.originLessonId(), originId)) {
                        originConflict = conflict;
                        break;
                    }
                }
                if (originConflict != null) {
                    outcome = DeferredOutcome.CONFLICT.getCode();
                    reason = originConflict.reason();
                    reasonLabel = originConflict.reasonLabel();
                } else {
                    outcome = DeferredOutcome.NOT_PLACED.getCode();
                }
            }
            summaryItems.add(new DeferredSummaryItemVO(originId, origin.getStudentId(), studentName,
                    subjectIdOfLesson, subjectName, origin.getBelongMonth(), outcome, reason, reasonLabel,
                    newLessonId, date, slotId));
        }
        DeferredSummaryVO summary = new DeferredSummaryVO(plan.getDeferredBefore().size(), placedCount,
                leftCount, summaryItems);
        return new ScheduleSaveResultVO(saved, conflicts, bills, summary);
    }

    /** 应用计划中的可执行项：仅此处（锁 + plan 后）调用原业务写/状态步骤，语义与原 save 逐条一致。 */
    private SavedChangeVO applyPlanItem(Long teacherId, SourceClient source, SchedulePlanItem item) {
        ScheduleChangeType type = ScheduleChangeType.of(item.getType());
        switch (type) {
            case ADD -> {
                Lesson created = lessonStateService.createOnSchedule(teacherId, item.getNewCourse(),
                        item.getTargetDate(), item.getTargetSlot(), source, "排课新增");
                return new SavedChangeVO(item.getClientId(), type.getCode(), created.getId(), null, null);
            }
            case MOVE -> {
                LessonStateService.RescheduleResult result = lessonStateService.reschedule(
                        item.getLesson(), item.getTargetDate(), item.getTargetSlot(), source, OpMeta.empty());
                return new SavedChangeVO(item.getClientId(), type.getCode(), item.getLesson().getId(),
                        result.newLesson().getId(), null);
            }
            case REMOVE -> {
                lessonStateService.cancelUnbilled(item.getLesson(), source, new OpMeta("取消排课", null));
                return new SavedChangeVO(item.getClientId(), type.getCode(), item.getLesson().getId(), null, null);
            }
            case UPDATE -> {
                Lesson lesson = item.getLesson();
                if (item.isStudentChanged()) {
                    lessonStateService.cancelUnbilled(lesson, source, new OpMeta("取消排课（更换学生）", null));
                    Lesson created = lessonStateService.createOnSchedule(teacherId, item.getNewCourse(),
                            item.getTargetDate(), item.getTargetSlot(), source,
                            "修改课次更换学生，自课次 " + lesson.getId());
                    return new SavedChangeVO(item.getClientId(), type.getCode(), lesson.getId(), created.getId(), null);
                }
                LessonStateService.RescheduleResult result = lessonStateService.reschedule(
                        lesson, item.getTargetDate(), item.getTargetSlot(), source, OpMeta.empty());
                return new SavedChangeVO(item.getClientId(), type.getCode(), lesson.getId(),
                        result.newLesson().getId(), null);
            }
            case DEFER_MAKEUP -> {
                LessonStateService.MakeupResult result = lessonStateService.makeupFromDeferred(
                        item.getOrigin(), item.getTargetDate(), item.getTargetSlot(), item.getNewCourse(),
                        source, new OpMeta("顺延补课", null));
                return new SavedChangeVO(item.getClientId(), type.getCode(), result.newLesson().getId(), null,
                        item.getOriginLessonId());
            }
            default -> throw new IllegalStateException("未知的排课变更类型: " + item.getType());
        }
    }

    /** 旧实现（tasks 4.1 前的保存编排）；保留仅作迁移对照，不再被任何入口调用。 */
    @Transactional(rollbackFor = Exception.class)
    private ScheduleSaveResultVO saveLegacy(Long teacherId, SourceClient source, ScheduleSaveRequest req) {
        // 排课计划、写入、出账重算必须同一事务持有教师锁，避免并发排课/出账看到同一空档。
        teacherWriteLock.lock(teacherId);
        // ---- 步骤 1：请求级校验（失败整单回滚）
        if (req == null || req.changes() == null) {
            throw BizException.param("changes", "changes 不能为空");
        }
        Subject subject = subjectService.getEnabledOrThrow(req.subjectId());
        YearMonth month = MonthUtil.parse(req.month());
        LocalDate today = DateTimeUtil.today();
        YearMonth cur = YearMonth.from(today);
        if (!editablePolicy.isMonthEditable(month, today)) {
            throw BizException.of(ErrorCode.SCHEDULE_READONLY, "排课月份超出可编辑范围");
        }

        validateLegacyChanges(req.changes(), month, today);

        // ---- 步骤 2：预加载内存态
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
                .eq(Lesson::getStatus, com.css.common.enums.LessonStatus.DEFERRED_PENDING.getCode())
                .orderByAsc(Lesson::getId));
        Map<Long, Lesson> deferredById = new LinkedHashMap<>();
        for (Lesson lesson : deferredBefore) {
            deferredById.put(lesson.getId(), lesson);
        }

        // ---- 步骤 3：逐条处理 changes
        List<SavedChangeVO> saved = new ArrayList<>();
        List<ScheduleConflictVO> conflicts = new ArrayList<>();
        Set<Long> usedLessonIds = new HashSet<>();
        Set<Long> usedOriginIds = new HashSet<>();
        Set<Long> placedOriginIds = new LinkedHashSet<>();
        Map<Long, ScheduleConflictReason> conflictOriginReason = new LinkedHashMap<>();
        Map<Long, SavedChangeVO> placedByOrigin = new LinkedHashMap<>();
        Map<Long, LocalDate> placedDate = new LinkedHashMap<>();
        Map<Long, Long> placedSlot = new LinkedHashMap<>();

        for (ScheduleChangeRequest change : req.changes()) {
            ScheduleChangeType type = ScheduleChangeType.of(change.type());
            switch (type) {
                case ADD -> processAdd(change, teacherId, source, month, today, poolCourse, slotById,
                        studentNameById, state, saved, conflicts);
                case MOVE -> processMove(change, teacherId, source, month, today, subject.getId(),
                        lessonById, courseById, slotById, studentNameById, state, usedLessonIds, saved, conflicts);
                case REMOVE -> processRemove(change, source, month, today, subject.getId(), lessonById,
                        courseById, studentNameById, state, usedLessonIds, saved, conflicts);
                case UPDATE -> processUpdate(change, teacherId, source, month, today, subject.getId(),
                        lessonById, courseById, poolCourse, slotById, studentNameById, state, usedLessonIds,
                        saved, conflicts);
                case DEFER_MAKEUP -> processDeferredMakeup(change, teacherId, source, subject.getId(),
                        deferredById, courseById, poolCourse, slotById, studentNameById, state, usedOriginIds,
                        placedOriginIds, conflictOriginReason, placedByOrigin, placedDate, placedSlot,
                        saved, conflicts);
                default -> throw new IllegalStateException("未知变更类型: " + type);
            }
        }

        // ---- 步骤 4：保存后出账/重算
        List<BillGenerateEntryVO> bills = billingService.generateForMonth(teacherId, month).bills();

        // ---- 步骤 5：顺延汇总
        Long leftRaw = lessonMapper.selectCount(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStatus, com.css.common.enums.LessonStatus.DEFERRED_PENDING.getCode()));
        int leftCount = leftRaw == null ? 0 : leftRaw.intValue();
        DeferredSummaryVO summary = buildDeferredSummary(deferredBefore, leftCount, placedOriginIds.size(),
                placedByOrigin, placedDate, placedSlot, conflictOriginReason, courseById, studentById,
                subjectNameById);

        return new ScheduleSaveResultVO(saved, conflicts, bills, summary);
    }

    private void validateLegacyChanges(List<ScheduleChangeRequest> changes, YearMonth month, LocalDate today) {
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
            // 目标日期必须在 month 内；当月已过日期整单拒绝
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
                if (!editablePolicy.isDateEditable(month, targetDate, today)) {
                    throw BizException.of(ErrorCode.SCHEDULE_READONLY, "该日期不在可编辑范围内");
                }
            }
        }
    }

    private DeferredSummaryVO buildDeferredSummary(List<Lesson> deferredBefore, int leftCount, int placedCount,
                                                   Map<Long, SavedChangeVO> placedByOrigin,
                                                   Map<Long, LocalDate> placedDate, Map<Long, Long> placedSlot,
                                                   Map<Long, ScheduleConflictReason> conflictOriginReason,
                                                   Map<Long, Course> courseById, Map<Long, Student> studentById,
                                                   Map<Long, String> subjectNameById) {
        List<DeferredSummaryItemVO> items = new ArrayList<>();
        for (Lesson origin : deferredBefore) {
            Long originId = origin.getId();
            Course course = courseById.get(origin.getCourseId());
            Student student = studentById.get(origin.getStudentId());
            Long subjectIdOfLesson = course == null ? null : course.getSubjectId();
            String studentName = student == null ? null : student.getName();
            String subjectName = subjectIdOfLesson == null ? null : subjectNameById.get(subjectIdOfLesson);

            String outcome;
            String reason = null;
            String reasonLabel = null;
            Long newLessonId = null;
            LocalDate date = null;
            Long slotId = null;
            if (placedByOrigin.containsKey(originId)) {
                outcome = DeferredOutcome.PLACED.getCode();
                SavedChangeVO sc = placedByOrigin.get(originId);
                newLessonId = sc.lessonId();
                date = placedDate.get(originId);
                slotId = placedSlot.get(originId);
            } else if (conflictOriginReason.containsKey(originId)) {
                outcome = DeferredOutcome.CONFLICT.getCode();
                reason = conflictOriginReason.get(originId).getCode();
                reasonLabel = conflictOriginReason.get(originId).getLabel();
            } else {
                outcome = DeferredOutcome.NOT_PLACED.getCode();
            }
            items.add(new DeferredSummaryItemVO(originId, origin.getStudentId(), studentName,
                    subjectIdOfLesson, subjectName, origin.getBelongMonth(), outcome, reason, reasonLabel,
                    newLessonId, date, slotId));
        }
        return new DeferredSummaryVO(deferredBefore.size(), placedCount, leftCount, items);
    }

    // ------------------------------------------------------------------ ADD

    private void processAdd(ScheduleChangeRequest change, Long teacherId, SourceClient source, YearMonth month,
                            LocalDate today, Map<Long, Course> poolCourse, Map<Long, Slot> slotById,
                            Map<Long, String> studentNameById, ScheduleConflictChecker.ScheduleState state,
                            List<SavedChangeVO> saved, List<ScheduleConflictVO> conflicts) {
        LocalDate date = parseDate(change.date(), "date");
        if (!poolCourse.containsKey(change.studentId())) {
            conflicts.add(conflict(change, null, date, change.slotId(), change.studentId(), null, null,
                    ScheduleConflictReason.STUDENT_NOT_AVAILABLE, null));
            return;
        }
        Slot slot = slotById.get(change.slotId());
        if (slot == null) {
            conflicts.add(conflict(change, null, date, change.slotId(), change.studentId(), null, null,
                    ScheduleConflictReason.SLOT_NOT_FOUND, null));
            return;
        }
        ConflictOccupantVO occupied = conflictChecker.checkCellOccupied(state, date, slot.getId(), null).orElse(null);
        if (occupied != null) {
            conflicts.add(conflict(change, null, date, slot.getId(), change.studentId(), null, null,
                    ScheduleConflictReason.CELL_OCCUPIED, occupied));
            return;
        }
        ConflictOccupantVO overlap = conflictChecker.checkStudentOverlap(
                state, change.studentId(), date, slot, null).orElse(null);
        if (overlap != null) {
            conflicts.add(conflict(change, null, date, slot.getId(), change.studentId(), null, null,
                    ScheduleConflictReason.TIME_OVERLAP, overlap));
            return;
        }
        ConflictOccupantVO teacherOverlap = conflictChecker.checkTeacherOverlap(
                state, teacherId, date, slot, null).orElse(null);
        if (teacherOverlap != null) {
            conflicts.add(conflict(change, null, date, slot.getId(), change.studentId(), null, null,
                    ScheduleConflictReason.TEACHER_TIME_OVERLAP, teacherOverlap));
            return;
        }
        Lesson created = lessonStateService.createOnSchedule(teacherId, poolCourse.get(change.studentId()),
                date, slot, source, "排课新增");
        state.addLesson(created, studentNameById.get(created.getStudentId()));
        saved.add(new SavedChangeVO(change.clientId(), ScheduleChangeType.ADD.getCode(),
                created.getId(), null, null));
    }

    // ------------------------------------------------------------------ MOVE

    private void processMove(ScheduleChangeRequest change, Long teacherId, SourceClient source, YearMonth month,
                             LocalDate today, Long subjectId, Map<Long, Lesson> lessonById,
                             Map<Long, Course> courseById, Map<Long, Slot> slotById,
                             Map<Long, String> studentNameById, ScheduleConflictChecker.ScheduleState state,
                             Set<Long> usedLessonIds, List<SavedChangeVO> saved, List<ScheduleConflictVO> conflicts) {
        if (!usedLessonIds.add(change.lessonId())) {
            conflicts.add(conflict(change, change.lessonId(), null, change.toSlotId(), null, change.lessonId(), null,
                    ScheduleConflictReason.DUPLICATE_CHANGE, null));
            return;
        }
        Lesson lesson = lessonById.get(change.lessonId());
        if (lesson == null) {
            conflicts.add(conflict(change, change.lessonId(), null, change.toSlotId(), null, change.lessonId(), null,
                    ScheduleConflictReason.LESSON_NOT_FOUND, null));
            return;
        }
        String mismatch = checkSourceLesson(lesson, subjectId, courseById, month, today);
        if (mismatch != null) {
            conflicts.add(conflict(change, change.lessonId(), lesson.getLessonDate(), lesson.getSlotId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.of(mismatch), null));
            return;
        }
        LocalDate toDate = parseDate(change.toDate(), "toDate");
        Slot toSlot = slotById.get(change.toSlotId());
        if (toSlot == null) {
            conflicts.add(conflict(change, change.lessonId(), toDate, change.toSlotId(), lesson.getStudentId(),
                    lesson.getId(), null, ScheduleConflictReason.SLOT_NOT_FOUND, null));
            return;
        }
        if (toDate.equals(lesson.getLessonDate()) && Objects.equals(toSlot.getId(), lesson.getSlotId())) {
            conflicts.add(conflict(change, change.lessonId(), toDate, toSlot.getId(), lesson.getStudentId(),
                    lesson.getId(), null, ScheduleConflictReason.INVALID_CHANGE, null));
            return;
        }
        if (!YearMonth.from(toDate).equals(YearMonth.from(lesson.getLessonDate()))) {
            conflicts.add(conflict(change, change.lessonId(), toDate, toSlot.getId(), lesson.getStudentId(),
                    lesson.getId(), null, ScheduleConflictReason.CROSS_MONTH_NOT_ALLOWED, null));
            return;
        }
        ConflictOccupantVO occupied = conflictChecker.checkCellOccupied(state, toDate, toSlot.getId(), lesson.getId()).orElse(null);
        if (occupied != null) {
            conflicts.add(conflict(change, change.lessonId(), toDate, toSlot.getId(), lesson.getStudentId(),
                    lesson.getId(), null, ScheduleConflictReason.CELL_OCCUPIED, occupied));
            return;
        }
        ConflictOccupantVO overlap = conflictChecker.checkStudentOverlap(
                state, lesson.getStudentId(), toDate, toSlot, lesson.getId()).orElse(null);
        if (overlap != null) {
            conflicts.add(conflict(change, change.lessonId(), toDate, toSlot.getId(), lesson.getStudentId(),
                    lesson.getId(), null, ScheduleConflictReason.TIME_OVERLAP, overlap));
            return;
        }
        ConflictOccupantVO teacherOverlap = conflictChecker.checkTeacherOverlap(
                state, teacherId, toDate, toSlot, lesson.getId()).orElse(null);
        if (teacherOverlap != null) {
            conflicts.add(conflict(change, change.lessonId(), toDate, toSlot.getId(), lesson.getStudentId(),
                    lesson.getId(), null, ScheduleConflictReason.TEACHER_TIME_OVERLAP, teacherOverlap));
            return;
        }
        LessonStateService.RescheduleResult result = lessonStateService.reschedule(
                lesson, toDate, toSlot, source, OpMeta.empty());
        state.removeLesson(lesson);
        state.addLesson(result.newLesson(), studentNameById.get(result.newLesson().getStudentId()));
        saved.add(new SavedChangeVO(change.clientId(), ScheduleChangeType.MOVE.getCode(),
                lesson.getId(), result.newLesson().getId(), null));
    }

    // ------------------------------------------------------------------ REMOVE

    private void processRemove(ScheduleChangeRequest change, SourceClient source, YearMonth month, LocalDate today,
                               Long subjectId, Map<Long, Lesson> lessonById, Map<Long, Course> courseById,
                               Map<Long, String> studentNameById, ScheduleConflictChecker.ScheduleState state,
                               Set<Long> usedLessonIds, List<SavedChangeVO> saved, List<ScheduleConflictVO> conflicts) {
        if (!usedLessonIds.add(change.lessonId())) {
            conflicts.add(conflict(change, change.lessonId(), null, null, null, change.lessonId(), null,
                    ScheduleConflictReason.DUPLICATE_CHANGE, null));
            return;
        }
        Lesson lesson = lessonById.get(change.lessonId());
        if (lesson == null) {
            conflicts.add(conflict(change, change.lessonId(), null, null, null, change.lessonId(), null,
                    ScheduleConflictReason.LESSON_NOT_FOUND, null));
            return;
        }
        String mismatch = checkSourceLesson(lesson, subjectId, courseById, month, today);
        if (mismatch != null) {
            conflicts.add(conflict(change, change.lessonId(), lesson.getLessonDate(), lesson.getSlotId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.of(mismatch), null));
            return;
        }
        if (lesson.getBillId() != null) {
            conflicts.add(conflict(change, change.lessonId(), lesson.getLessonDate(), lesson.getSlotId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.BILLED_CANNOT_REMOVE, null));
            return;
        }
        lessonStateService.cancelUnbilled(lesson, source, new OpMeta("取消排课", null));
        state.removeLesson(lesson);
        saved.add(new SavedChangeVO(change.clientId(), ScheduleChangeType.REMOVE.getCode(),
                lesson.getId(), null, null));
    }

    // ------------------------------------------------------------------ UPDATE

    private void processUpdate(ScheduleChangeRequest change, Long teacherId, SourceClient source, YearMonth month,
                               LocalDate today, Long subjectId, Map<Long, Lesson> lessonById,
                               Map<Long, Course> courseById, Map<Long, Course> poolCourse, Map<Long, Slot> slotById,
                               Map<Long, String> studentNameById, ScheduleConflictChecker.ScheduleState state,
                               Set<Long> usedLessonIds, List<SavedChangeVO> saved, List<ScheduleConflictVO> conflicts) {
        if (!usedLessonIds.add(change.lessonId())) {
            conflicts.add(conflict(change, change.lessonId(), null, change.slotId(), null, change.lessonId(), null,
                    ScheduleConflictReason.DUPLICATE_CHANGE, null));
            return;
        }
        Lesson lesson = lessonById.get(change.lessonId());
        if (lesson == null) {
            conflicts.add(conflict(change, change.lessonId(), null, change.slotId(), null, change.lessonId(), null,
                    ScheduleConflictReason.LESSON_NOT_FOUND, null));
            return;
        }
        String mismatch = checkSourceLesson(lesson, subjectId, courseById, month, today);
        if (mismatch != null) {
            conflicts.add(conflict(change, change.lessonId(), lesson.getLessonDate(), lesson.getSlotId(),
                    lesson.getStudentId(), lesson.getId(), null, ScheduleConflictReason.of(mismatch), null));
            return;
        }

        boolean studentChanged = change.studentId() != null && !Objects.equals(change.studentId(), lesson.getStudentId());
        LocalDate targetDate = change.date() == null ? lesson.getLessonDate() : parseDate(change.date(), "date");
        Long targetSlotId = change.slotId() == null ? lesson.getSlotId() : change.slotId();
        Slot targetSlot;
        if (change.slotId() != null) {
            targetSlot = slotById.get(change.slotId());
        } else {
            // 未传 slotId：优先当前模板，模板已删除则回退原课次快照（视作同格）
            targetSlot = slotById.get(lesson.getSlotId());
            if (targetSlot == null) {
                targetSlot = slotFromSnapshot(lesson);
            }
        }
        if (targetSlot == null) {
            conflicts.add(conflict(change, change.lessonId(), targetDate, targetSlotId, lesson.getStudentId(),
                    lesson.getId(), null, ScheduleConflictReason.SLOT_NOT_FOUND, null));
            return;
        }
        if (!studentChanged && targetDate.equals(lesson.getLessonDate())
                && Objects.equals(targetSlotId, lesson.getSlotId())) {
            conflicts.add(conflict(change, change.lessonId(), targetDate, targetSlotId, lesson.getStudentId(),
                    lesson.getId(), null, ScheduleConflictReason.INVALID_CHANGE, null));
            return;
        }

        if (studentChanged) {
            if (lesson.getBillId() != null) {
                conflicts.add(conflict(change, change.lessonId(), targetDate, targetSlotId, change.studentId(),
                        lesson.getId(), null, ScheduleConflictReason.BILLED_CANNOT_CHANGE_STUDENT, null));
                return;
            }
            if (!poolCourse.containsKey(change.studentId())) {
                conflicts.add(conflict(change, change.lessonId(), targetDate, targetSlotId, change.studentId(),
                        lesson.getId(), null, ScheduleConflictReason.STUDENT_NOT_AVAILABLE, null));
                return;
            }
            if (hasUpdateConflict(change, change.studentId(), teacherId, lesson, targetDate, targetSlotId,
                    targetSlot, state, conflicts)) {
                return;
            }
            lessonStateService.cancelUnbilled(lesson, source, new OpMeta("取消排课（更换学生）", null));
            Course newCourse = poolCourse.get(change.studentId());
            Lesson created = lessonStateService.createOnSchedule(teacherId, newCourse, targetDate, targetSlot,
                    source, "修改课次更换学生，自课次 " + lesson.getId());
            state.removeLesson(lesson);
            state.addLesson(created, studentNameById.get(created.getStudentId()));
            saved.add(new SavedChangeVO(change.clientId(), ScheduleChangeType.UPDATE.getCode(),
                    lesson.getId(), created.getId(), null));
        } else {
            // 仅改日期/时段：按 MOVE 语义（同月）
            if (hasUpdateConflict(change, lesson.getStudentId(), teacherId, lesson, targetDate, targetSlotId,
                    targetSlot, state, conflicts)) {
                return;
            }
            LessonStateService.RescheduleResult result = lessonStateService.reschedule(
                    lesson, targetDate, targetSlot, source, OpMeta.empty());
            state.removeLesson(lesson);
            state.addLesson(result.newLesson(), studentNameById.get(result.newLesson().getStudentId()));
            saved.add(new SavedChangeVO(change.clientId(), ScheduleChangeType.UPDATE.getCode(),
                    lesson.getId(), result.newLesson().getId(), null));
        }
    }

    private boolean hasUpdateConflict(ScheduleChangeRequest change, Long studentId, Long teacherId, Lesson lesson,
                                      LocalDate targetDate, Long targetSlotId, Slot targetSlot,
                                      ScheduleConflictChecker.ScheduleState state,
                                      List<ScheduleConflictVO> conflicts) {
        ConflictOccupantVO occupied = conflictChecker.checkCellOccupied(
                state, targetDate, targetSlotId, lesson.getId()).orElse(null);
        if (occupied != null) {
            conflicts.add(conflict(change, change.lessonId(), targetDate, targetSlotId, studentId,
                    lesson.getId(), null, ScheduleConflictReason.CELL_OCCUPIED, occupied));
            return true;
        }
        ConflictOccupantVO overlap = conflictChecker.checkStudentOverlap(
                state, studentId, targetDate, targetSlot, lesson.getId()).orElse(null);
        if (overlap != null) {
            conflicts.add(conflict(change, change.lessonId(), targetDate, targetSlotId, studentId,
                    lesson.getId(), null, ScheduleConflictReason.TIME_OVERLAP, overlap));
            return true;
        }
        ConflictOccupantVO teacherOverlap = conflictChecker.checkTeacherOverlap(
                state, teacherId, targetDate, targetSlot, lesson.getId()).orElse(null);
        if (teacherOverlap != null) {
            conflicts.add(conflict(change, change.lessonId(), targetDate, targetSlotId, studentId,
                    lesson.getId(), null, ScheduleConflictReason.TEACHER_TIME_OVERLAP, teacherOverlap));
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ DEFER_MAKEUP

    private void processDeferredMakeup(ScheduleChangeRequest change, Long teacherId, SourceClient source,
                                       Long subjectId, Map<Long, Lesson> deferredById, Map<Long, Course> courseById,
                                       Map<Long, Course> poolCourse, Map<Long, Slot> slotById,
                                       Map<Long, String> studentNameById, ScheduleConflictChecker.ScheduleState state,
                                       Set<Long> usedOriginIds, Set<Long> placedOriginIds,
                                       Map<Long, ScheduleConflictReason> conflictOriginReason,
                                       Map<Long, SavedChangeVO> placedByOrigin, Map<Long, LocalDate> placedDate,
                                       Map<Long, Long> placedSlot, List<SavedChangeVO> saved,
                                       List<ScheduleConflictVO> conflicts) {
        LocalDate date = parseDate(change.date(), "date");
        if (!usedOriginIds.add(change.originLessonId())) {
            conflicts.add(conflict(change, null, date, change.slotId(), null, null,
                    change.originLessonId(), ScheduleConflictReason.DUPLICATE_CHANGE, null));
            return;
        }
        // 预加载的 deferredById 仅含 DEFERRED_PENDING；非待排 origin 需按 ID 回查以区分
        // LESSON_NOT_FOUND（不存在/非本人）与 DEFERRED_NOT_PENDING（存在但状态不符）。
        Lesson origin = deferredById.get(change.originLessonId());
        if (origin == null) {
            Lesson loaded = lessonMapper.selectById(change.originLessonId());
            if (loaded != null && Objects.equals(loaded.getTeacherId(), teacherId)) {
                origin = loaded;
            }
        }
        if (origin == null) {
            conflicts.add(conflict(change, null, date, change.slotId(), null, null,
                    change.originLessonId(), ScheduleConflictReason.LESSON_NOT_FOUND, null));
            return;
        }
        if (!com.css.common.enums.LessonStatus.DEFERRED_PENDING.getCode().equals(origin.getStatus())) {
            conflicts.add(conflict(change, null, date, change.slotId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.DEFERRED_NOT_PENDING, null));
            conflictOriginReason.put(origin.getId(), ScheduleConflictReason.DEFERRED_NOT_PENDING);
            return;
        }
        Course originCourse = courseById.get(origin.getCourseId());
        Long subjectOfOrigin = originCourse == null ? null : originCourse.getSubjectId();
        if (!Objects.equals(subjectOfOrigin, subjectId)) {
            conflicts.add(conflict(change, null, date, change.slotId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.SUBJECT_MISMATCH, null));
            conflictOriginReason.put(origin.getId(), ScheduleConflictReason.SUBJECT_MISMATCH);
            return;
        }
        Course activeCourse = poolCourse.get(origin.getStudentId());
        if (activeCourse == null) {
            conflicts.add(conflict(change, null, date, change.slotId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.STUDENT_NOT_AVAILABLE, null));
            conflictOriginReason.put(origin.getId(), ScheduleConflictReason.STUDENT_NOT_AVAILABLE);
            return;
        }
        Slot slot = slotById.get(change.slotId());
        if (slot == null) {
            conflicts.add(conflict(change, null, date, change.slotId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.SLOT_NOT_FOUND, null));
            conflictOriginReason.put(origin.getId(), ScheduleConflictReason.SLOT_NOT_FOUND);
            return;
        }
        ConflictOccupantVO occupied = conflictChecker.checkCellOccupied(state, date, slot.getId(), null).orElse(null);
        if (occupied != null) {
            conflicts.add(conflict(change, null, date, slot.getId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.CELL_OCCUPIED, occupied));
            conflictOriginReason.put(origin.getId(), ScheduleConflictReason.CELL_OCCUPIED);
            return;
        }
        ConflictOccupantVO overlap = conflictChecker.checkStudentOverlap(
                state, origin.getStudentId(), date, slot, null).orElse(null);
        if (overlap != null) {
            conflicts.add(conflict(change, null, date, slot.getId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.TIME_OVERLAP, overlap));
            conflictOriginReason.put(origin.getId(), ScheduleConflictReason.TIME_OVERLAP);
            return;
        }
        ConflictOccupantVO teacherOverlap = conflictChecker.checkTeacherOverlap(
                state, teacherId, date, slot, null).orElse(null);
        if (teacherOverlap != null) {
            conflicts.add(conflict(change, null, date, slot.getId(), origin.getStudentId(), null,
                    origin.getId(), ScheduleConflictReason.TEACHER_TIME_OVERLAP, teacherOverlap));
            conflictOriginReason.put(origin.getId(), ScheduleConflictReason.TEACHER_TIME_OVERLAP);
            return;
        }
        LessonStateService.MakeupResult result = lessonStateService.makeupFromDeferred(
                origin, date, slot, activeCourse, source, new OpMeta("顺延补课", null));
        state.addLesson(result.newLesson(), studentNameById.get(result.newLesson().getStudentId()));
        SavedChangeVO sc = new SavedChangeVO(change.clientId(), ScheduleChangeType.DEFER_MAKEUP.getCode(),
                result.newLesson().getId(), null, origin.getId());
        saved.add(sc);
        placedOriginIds.add(origin.getId());
        placedByOrigin.put(origin.getId(), sc);
        placedDate.put(origin.getId(), date);
        placedSlot.put(origin.getId(), slot.getId());
    }

    // ------------------------------------------------------------------ 校验/工具

    /** MOVE/REMOVE/UPDATE 源课次校验：学科一致、状态可动、源日期可编辑；返回冲突 reason code 或 null。 */
    private String checkSourceLesson(Lesson lesson, Long subjectId, Map<Long, Course> courseById,
                                     YearMonth month, LocalDate today) {
        Course course = courseById.get(lesson.getCourseId());
        Long subjectOfLesson = course == null ? null : course.getSubjectId();
        if (!Objects.equals(subjectOfLesson, subjectId)) {
            return ScheduleConflictReason.SUBJECT_MISMATCH.getCode();
        }
        if (!isDateEditable(month, lesson.getLessonDate(), today)) {
            return ScheduleConflictReason.LESSON_DATE_READONLY.getCode();
        }
        if (!com.css.common.enums.LessonStatus.PENDING.getCode().equals(lesson.getStatus())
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
            case UPDATE -> require(change.lessonId() != null, "lessonId", "UPDATE 需提供 lessonId");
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

    private Map<Long, Course> loadCourses(Long teacherId) {
        List<Course> courses = courseMapper.selectList(new LambdaQueryWrapper<Course>()
                .eq(Course::getTeacherId, teacherId));
        Map<Long, Course> map = new LinkedHashMap<>();
        for (Course course : courses) {
            map.put(course.getId(), course);
        }
        return map;
    }

    private Map<Long, Student> loadStudents(java.util.Collection<Course> courses) {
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

    private Map<Long, Integer> loadPrices(Set<Long> studentIds, Long subjectId) {
        if (studentIds.isEmpty()) {
            return Map.of();
        }
        List<StudentPrice> prices = studentPriceMapper.selectList(new LambdaQueryWrapper<StudentPrice>()
                .in(StudentPrice::getStudentId, studentIds)
                .eq(StudentPrice::getSubjectId, subjectId));
        Map<Long, Integer> map = new HashMap<>();
        for (StudentPrice price : prices) {
            map.put(price.getStudentId(), price.getUnitPrice());
        }
        return map;
    }

    private SlotVO toSlotVO(Slot slot) {
        int minutes = (int) Duration.between(slot.getStartTime(), slot.getEndTime()).toMinutes();
        return new SlotVO(slot.getId(), slot.getName(), slot.getStartTime(), slot.getEndTime(),
                minutes, slot.getSortOrder() == null ? 0 : slot.getSortOrder());
    }

    private GridLessonVO toGridLesson(Lesson lesson, Map<Long, String> studentNameById,
                                       Map<Long, Course> courseById, Map<Long, String> subjectNameById) {
        Course course = courseById.get(lesson.getCourseId());
        Long subjectId = course == null ? null : course.getSubjectId();
        boolean pausedPending = Boolean.TRUE.equals(lesson.getPausedPending());
        return new GridLessonVO(
                lesson.getId(), lesson.getStudentId(), studentNameById.get(lesson.getStudentId()),
                subjectId, subjectId == null ? null : subjectNameById.get(subjectId),
                lesson.getStatus(), LessonStatusView.labelOf(lesson.getStatus(), pausedPending),
                pausedPending, lesson.getOriginType(),
                LessonOriginType.MAKEUP.getCode().equals(lesson.getOriginType()),
                lesson.getBillId(), lesson.getSlotStart(), lesson.getSlotEnd());
    }
}
