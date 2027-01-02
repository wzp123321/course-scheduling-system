package com.css.workbench.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.common.dict.DictService;
import com.css.common.dict.DictType;
import com.css.common.enums.LessonOriginType;
import com.css.common.file.UploadUrlSigner;
import com.css.common.enums.LessonStatus;
import com.css.common.enums.OperationAction;
import com.css.common.enums.OperationObjectType;
import com.css.common.log.AttachmentMapper;
import com.css.common.log.OperationLogMapper;
import com.css.common.log.entity.Attachment;
import com.css.common.log.vo.AttachmentVO;
import com.css.common.log.vo.OperationLogRow;
import com.css.common.util.DateTimeUtil;
import com.css.common.web.BizException;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonListQuery;
import com.css.lesson.mapper.LessonListRow;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.service.LessonService;
import com.css.workbench.vo.AttendanceDeferralsVO;
import com.css.workbench.vo.AttendanceLessonVO;
import com.css.workbench.vo.AttendanceMakeupVO;
import com.css.workbench.vo.AttendanceMonthVO;
import com.css.workbench.vo.AttendancePendingMonthVO;
import com.css.workbench.vo.AttendanceReasonVO;
import com.css.workbench.vo.AttendanceSlotVO;
import com.css.workbench.vo.AttendanceSummaryVO;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 工作台「上课情况」只读聚合。所有口径按有日期课次计算，原因/附件按一组课次批量读取，
 * 顺延链沿 originLessonId 追溯到请假或暂停来源；无日期顺延记录不占用网格。
 */
@Service
public class AttendanceService {

    private static final String DEFERRED_PENDING = LessonStatus.DEFERRED_PENDING.getCode();
    private static final String DEFERRED_SCHEDULED = LessonStatus.DEFERRED_SCHEDULED.getCode();
    private static final String LEAVE = LessonStatus.LEAVE.getCode();
    private static final String COMPLETED = LessonStatus.COMPLETED.getCode();
    private static final String PARTIAL = LessonStatus.PARTIAL.getCode();
    private static final String PENDING = LessonStatus.PENDING.getCode();
    private static final String MAKEUP = LessonOriginType.MAKEUP.getCode();
    private static final String DEFER = LessonOriginType.DEFER.getCode();

    private static final Set<String> LEAVE_ACTIONS = Set.of(
            OperationAction.LESSON_LEAVE.getCode(), OperationAction.LESSON_CORRECT_TO_LEAVE.getCode());
    private static final Set<String> PAUSE_ACTIONS = Set.of(
            OperationAction.LESSON_PAUSE_PENDING.getCode(), OperationAction.LESSON_PAUSE_RESUME.getCode());

    private final LessonMapper lessonMapper;
    private final OperationLogMapper operationLogMapper;
    private final AttachmentMapper attachmentMapper;
    private final DictService dictService;
    private final UploadUrlSigner uploadUrlSigner;

    public AttendanceService(LessonMapper lessonMapper, OperationLogMapper operationLogMapper,
                             AttachmentMapper attachmentMapper, DictService dictService,
                             UploadUrlSigner uploadUrlSigner) {
        this.lessonMapper = lessonMapper;
        this.operationLogMapper = operationLogMapper;
        this.attachmentMapper = attachmentMapper;
        this.dictService = dictService;
        this.uploadUrlSigner = uploadUrlSigner;
    }

    public AttendanceMonthVO month(Long teacherId, YearMonth month, Long studentId) {
        LocalDate today = DateTimeUtil.today();
        YearMonth target = month == null ? YearMonth.from(today) : month;
        String monthText = target.toString();
        if (studentId != null && operationLogMapper.countOwnedStudent(studentId, teacherId) == 0L) {
            throw BizException.notFound("学生");
        }

        // 1. 有日期课次（含全部状态/留痕），用于网格、时段快照和汇总。
        LessonListQuery query = new LessonListQuery();
        query.setTeacherId(teacherId);
        query.setStudentId(studentId);
        query.setMonthStart(target.atDay(1));
        query.setMonthEnd(target.atEndOfMonth());
        List<LessonListRow> rows = nullSafe(lessonMapper.selectRows(query));

        // 2. 本月产生的无日期顺延待排/已补。
        LessonListQuery deferralQuery = new LessonListQuery();
        deferralQuery.setTeacherId(teacherId);
        deferralQuery.setStudentId(studentId);
        deferralQuery.setBelongMonth(monthText);
        deferralQuery.setStatuses(List.of(DEFERRED_PENDING, DEFERRED_SCHEDULED));
        List<LessonListRow> deferralRows = nullSafe(lessonMapper.selectRows(deferralQuery));

        // 3. 载入课次及其来源链；补课指向的待排可能在上个月，不能只在当月数据中找。
        LessonGraph graph = loadLessonGraph(teacherId, rows, deferralRows);
        Map<Long, Lesson> lessons = graph.lessons();
        Map<Long, Lesson> deferredChildByOrigin = graph.deferredChildByOrigin();
        Map<Long, Lesson> makeupByDeferred = graph.makeupByDeferred();

        // 4. 批量查询课次留痕与学生暂停主记录（历史说明回退）。
        List<OperationLogRow> lessonLogRows = lessons.isEmpty() ? List.of()
                : nullSafe(operationLogMapper.selectRowsByObjectIds(teacherId,
                OperationObjectType.LESSON.getCode(), new ArrayList<>(lessons.keySet()), null));
        Map<Long, List<OperationLogRow>> logsByLesson = new HashMap<>();
        for (OperationLogRow log : lessonLogRows) {
            logsByLesson.computeIfAbsent(log.getObjectId(), key -> new ArrayList<>()).add(log);
        }
        Set<Long> studentIds = new LinkedHashSet<>();
        for (Lesson lesson : lessons.values()) {
            if (lesson.getStudentId() != null) {
                studentIds.add(lesson.getStudentId());
            }
        }
        List<OperationLogRow> pauseLogRows = studentIds.isEmpty() ? List.of()
                : nullSafe(operationLogMapper.selectRowsByObjectIds(teacherId,
                OperationObjectType.STUDENT.getCode(), new ArrayList<>(studentIds),
                OperationAction.STUDENT_PAUSE.getCode()));
        Map<Long, List<OperationLogRow>> pauseLogsByStudent = new HashMap<>();
        for (OperationLogRow log : pauseLogRows) {
            pauseLogsByStudent.computeIfAbsent(log.getObjectId(), key -> new ArrayList<>()).add(log);
        }
        Map<String, String> reasonLabels = new HashMap<>();
        dictService.items(DictType.ATTENDANCE_REASON).forEach(item -> reasonLabels.put(item.code(), item.label()));

        Resolver resolver = new Resolver(lessons, logsByLesson, pauseLogsByStudent, reasonLabels);
        Map<Long, Resolved> resolved = new HashMap<>();
        for (Long id : lessons.keySet()) {
            resolved.put(id, resolver.resolve(id));
        }
        Set<Long> attachmentLogIds = new LinkedHashSet<>();
        for (Resolved value : resolved.values()) {
            if (value.attachmentLogId() != null) {
                attachmentLogIds.add(value.attachmentLogId());
            }
        }
        Map<Long, List<AttachmentVO>> attachments = attachments(attachmentLogIds);

        // 5. 时隙、课次、顺延清单与汇总。
        List<LessonListRow> orderedRows = sortLessonRows(rows);
        List<AttendanceSlotVO> slots = buildSlots(orderedRows);
        List<AttendanceLessonVO> lessonItems = new ArrayList<>(orderedRows.size());
        for (LessonListRow row : orderedRows) {
            Lesson lesson = lessons.get(row.getId());
            Resolved value = resolved.get(row.getId());
            if (lesson == null || value == null) {
                continue;
            }
            lessonItems.add(item(lesson, row, value, attachments, lessons, logsByLesson,
                    deferredChildByOrigin, makeupByDeferred));
        }

        DeferralItems deferralResult = buildDeferralItems(deferralRows, lessons, resolved, attachments,
                logsByLesson, deferredChildByOrigin, makeupByDeferred);
        List<AttendanceLessonVO> deferralItems = deferralResult.items();
        int pendingNow = deferralResult.pendingNow();
        int scheduledNow = deferralResult.scheduledNow();
        List<Lesson> historicalPending = nullSafe(lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .select(Lesson::getBelongMonth)
                .eq(Lesson::getTeacherId, teacherId)
                .eq(studentId != null, Lesson::getStudentId, studentId)
                .eq(Lesson::getStatus, DEFERRED_PENDING)
                .lt(Lesson::getBelongMonth, monthText)));
        Map<String, Integer> historicalByMonth = new TreeMap<>(Comparator.reverseOrder());
        for (Lesson historicalLesson : historicalPending) {
            if (historicalLesson.getBelongMonth() != null) {
                historicalByMonth.merge(historicalLesson.getBelongMonth(), 1, Integer::sum);
            }
        }
        List<AttendancePendingMonthVO> historyPendingMonths = historicalByMonth.entrySet().stream()
                .map(entry -> new AttendancePendingMonthVO(entry.getKey(), entry.getValue()))
                .toList();
        int historyPendingCount = historicalPending.size();
        AttendanceDeferralsVO deferrals = new AttendanceDeferralsVO(deferralItems, pendingNow,
                scheduledNow, historyPendingCount, historyPendingMonths);

        return new AttendanceMonthVO(monthText, today, slots, lessonItems, deferrals,
                summary(orderedRows));
    }

    private List<LessonListRow> sortLessonRows(List<LessonListRow> rows) {
        List<LessonListRow> orderedRows = new ArrayList<>(rows);
        orderedRows.sort(Comparator.comparing(LessonListRow::getLessonDate,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(LessonListRow::getSlotStart, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(LessonListRow::getSlotEnd, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(LessonListRow::getId, Comparator.nullsLast(Comparator.naturalOrder())));
        return orderedRows;
    }

    private LessonGraph loadLessonGraph(Long teacherId, List<LessonListRow> rows, List<LessonListRow> deferralRows) {
        Set<Long> initialIds = new LinkedHashSet<>();
        for (LessonListRow row : rows) {
            initialIds.add(row.getId());
        }
        for (LessonListRow row : deferralRows) {
            initialIds.add(row.getId());
        }
        Map<Long, Lesson> lessons = new LinkedHashMap<>();
        if (!initialIds.isEmpty()) {
            for (Lesson lesson : lessonMapper.selectBatchIds(initialIds)) {
                if (lesson != null && teacherId.equals(lesson.getTeacherId())) {
                    lessons.put(lesson.getId(), lesson);
                }
            }
        }
        Deque<Long> queue = new ArrayDeque<>(lessons.keySet());
        Set<Long> expanded = new HashSet<>();
        while (!queue.isEmpty()) {
            Long id = queue.removeFirst();
            if (!expanded.add(id)) {
                continue;
            }
            Lesson current = lessons.get(id);
            Long originId = current == null ? null : current.getOriginLessonId();
            if (originId != null && !lessons.containsKey(originId)) {
                Lesson origin = lessonMapper.selectById(originId);
                if (origin != null && teacherId.equals(origin.getTeacherId())) {
                    lessons.put(originId, origin);
                    queue.addLast(originId);
                }
            }
        }
        // 已补的待排 → 新 MAKEUP 课次（用于清单里的“已补”去向）。
        List<Long> deferralIds = deferralRows.stream().map(LessonListRow::getId).toList();
        if (!deferralIds.isEmpty()) {
            List<Lesson> makeups = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                    .eq(Lesson::getTeacherId, teacherId)
                    .eq(Lesson::getOriginType, MAKEUP)
                    .in(Lesson::getOriginLessonId, deferralIds)
                    .orderByAsc(Lesson::getId));
            for (Lesson makeup : makeups) {
                lessons.putIfAbsent(makeup.getId(), makeup);
            }
        }

        Map<Long, Lesson> deferredChildByOrigin = new HashMap<>();
        Map<Long, Lesson> makeupByDeferred = new HashMap<>();
        for (Lesson lesson : lessons.values()) {
            if (lesson.getOriginLessonId() == null) {
                continue;
            }
            if (DEFER.equals(lesson.getOriginType())) {
                Lesson previous = deferredChildByOrigin.get(lesson.getOriginLessonId());
                if (previous == null || bigger(lesson.getId(), previous.getId())) {
                    deferredChildByOrigin.put(lesson.getOriginLessonId(), lesson);
                }
            } else if (MAKEUP.equals(lesson.getOriginType())) {
                Lesson previous = makeupByDeferred.get(lesson.getOriginLessonId());
                if (previous == null || bigger(lesson.getId(), previous.getId())) {
                    makeupByDeferred.put(lesson.getOriginLessonId(), lesson);
                }
            }
        }
        return new LessonGraph(lessons, deferredChildByOrigin, makeupByDeferred);
    }

    private DeferralItems buildDeferralItems(List<LessonListRow> deferralRows, Map<Long, Lesson> lessons,
                                             Map<Long, Resolved> resolved,
                                             Map<Long, List<AttachmentVO>> attachments,
                                             Map<Long, List<OperationLogRow>> logsByLesson,
                                             Map<Long, Lesson> deferredChildByOrigin,
                                             Map<Long, Lesson> makeupByDeferred) {
        List<LessonListRow> orderedDeferrals = new ArrayList<>(deferralRows);
        orderedDeferrals.sort(Comparator.comparing((LessonListRow row) -> originalDate(lessons.get(row.getId()), lessons),
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(LessonListRow::getSlotStart, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(LessonListRow::getId, Comparator.nullsLast(Comparator.naturalOrder())));
        List<AttendanceLessonVO> deferralItems = new ArrayList<>(orderedDeferrals.size());
        int pendingNow = 0;
        int scheduledNow = 0;
        for (LessonListRow row : orderedDeferrals) {
            Lesson lesson = lessons.get(row.getId());
            Resolved value = resolved.get(row.getId());
            if (lesson == null || value == null) {
                continue;
            }
            if (DEFERRED_PENDING.equals(lesson.getStatus())) {
                pendingNow++;
            } else if (DEFERRED_SCHEDULED.equals(lesson.getStatus())) {
                scheduledNow++;
            }
            deferralItems.add(item(lesson, row, value, attachments, lessons, logsByLesson,
                    deferredChildByOrigin, makeupByDeferred));
        }
        return new DeferralItems(deferralItems, pendingNow, scheduledNow);
    }

    private record LessonGraph(Map<Long, Lesson> lessons, Map<Long, Lesson> deferredChildByOrigin,
                               Map<Long, Lesson> makeupByDeferred) {
    }

    private record DeferralItems(List<AttendanceLessonVO> items, int pendingNow, int scheduledNow) {
    }

    private AttendanceLessonVO item(Lesson lesson, LessonListRow row, Resolved value,
                                    Map<Long, List<AttachmentVO>> attachments,
                                    Map<Long, Lesson> lessons,
                                    Map<Long, List<OperationLogRow>> logsByLesson,
                                    Map<Long, Lesson> deferredChildByOrigin,
                                    Map<Long, Lesson> makeupByDeferred) {
        OperationLogRow displayLog = value.log() != null ? value.log() : last(logsByLesson.get(lesson.getId()));
        AttendanceReasonVO reason = new AttendanceReasonVO(value.state(), value.type(),
                value.type() == null ? null : value.typeLabel(), value.detail(),
                value.attachmentLogId() == null ? List.of()
                        : attachments.getOrDefault(value.attachmentLogId(), List.of()));
        Long relatedDeferredId = null;
        String status = lesson.getStatus();
        if (LEAVE.equals(status)) {
            Lesson child = deferredChildByOrigin.get(lesson.getId());
            relatedDeferredId = child == null ? null : child.getId();
        } else if (DEFERRED_PENDING.equals(status) || DEFERRED_SCHEDULED.equals(status)) {
            relatedDeferredId = lesson.getId();
        } else if (MAKEUP.equals(lesson.getOriginType())) {
            relatedDeferredId = lesson.getOriginLessonId();
        }
        AttendanceMakeupVO makeup = null;
        if (DEFERRED_PENDING.equals(status) || DEFERRED_SCHEDULED.equals(status)) {
            Lesson destination = makeupByDeferred.get(lesson.getId());
            if (destination != null) {
                makeup = toMakeup(destination);
            }
        } else if (MAKEUP.equals(lesson.getOriginType()) && lesson.getLessonDate() != null) {
            makeup = toMakeup(lesson);
        }
        return new AttendanceLessonVO(LessonService.toListItem(row), reason, relatedDeferredId,
                originalDate(lesson, lessons), makeup,
                displayLog == null ? null : displayLog.getActorName(),
                displayLog == null ? null : displayLog.getCreatedAt(),
                displayLog == null ? null : displayLog.getAction(),
                displayLog == null ? null : OperationAction.labelOf(displayLog.getAction()));
    }

    private static AttendanceMakeupVO toMakeup(Lesson lesson) {
        return new AttendanceMakeupVO(lesson.getId(), lesson.getLessonDate(), lesson.getSlotName(),
                lesson.getSlotStart(), lesson.getSlotEnd(), lesson.getStatus());
    }

    private static List<AttendanceSlotVO> buildSlots(List<LessonListRow> rows) {
        Map<String, AttendanceSlotVO> slots = new LinkedHashMap<>();
        for (LessonListRow row : rows) {
            String key = slotKey(row.getSlotName(), row.getSlotStart(), row.getSlotEnd());
            slots.putIfAbsent(key, new AttendanceSlotVO(key, row.getSlotName(),
                    row.getSlotStart(), row.getSlotEnd()));
        }
        List<AttendanceSlotVO> result = new ArrayList<>(slots.values());
        result.sort(Comparator.comparing(AttendanceSlotVO::slotStart, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(AttendanceSlotVO::slotEnd, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(AttendanceSlotVO::slotName, Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    private static String slotKey(String name, java.time.LocalTime start, java.time.LocalTime end) {
        return String.valueOf(name) + "|" + start + "|" + end;
    }

    private static AttendanceSummaryVO summary(List<LessonListRow> rows) {
        int completed = 0;
        int partial = 0;
        int leave = 0;
        int paused = 0;
        int waiting = 0;
        int actualMinutes = 0;
        int shortMinutes = 0;
        int makeupAttended = 0;
        for (LessonListRow row : rows) {
            String status = row.getStatus();
            boolean pausedPending = Boolean.TRUE.equals(row.getPausedPending());
            if (COMPLETED.equals(status)) {
                completed++;
                actualMinutes += row.getActualMinutes() != null ? row.getActualMinutes()
                        : (row.getPlannedMinutes() == null ? 0 : row.getPlannedMinutes());
                shortMinutes += row.getShortMinutes() == null ? 0 : row.getShortMinutes();
                if (MAKEUP.equals(row.getOriginType())) {
                    makeupAttended++;
                }
            } else if (PARTIAL.equals(status)) {
                partial++;
                actualMinutes += row.getActualMinutes() == null ? 0 : row.getActualMinutes();
                shortMinutes += row.getShortMinutes() == null ? 0 : row.getShortMinutes();
                if (MAKEUP.equals(row.getOriginType())) {
                    makeupAttended++;
                }
            } else if (LEAVE.equals(status)) {
                leave++;
            } else if (PENDING.equals(status)) {
                if (pausedPending) {
                    paused++;
                } else {
                    waiting++;
                }
            }
        }
        int attended = completed + partial;
        return new AttendanceSummaryVO(completed, partial, leave, paused, waiting, attended,
                leave + paused, actualMinutes, shortMinutes, makeupAttended);
    }

    private Map<Long, List<AttachmentVO>> attachments(Collection<Long> logIds) {
        Map<Long, List<AttachmentVO>> map = new HashMap<>();
        if (logIds.isEmpty()) {
            return map;
        }
        for (Attachment attachment : nullSafe(attachmentMapper.selectByLogIds(new ArrayList<>(logIds)))) {
            map.computeIfAbsent(attachment.getLogId(), key -> new ArrayList<>())
                    .add(new AttachmentVO(attachment.getId(), uploadUrlSigner.sign(attachment.getUrl())));
        }
        return map;
    }

    private static <T> List<T> nullSafe(List<T> rows) {
        return rows == null ? List.of() : rows;
    }

    private static OperationLogRow last(List<OperationLogRow> rows) {
        return rows == null || rows.isEmpty() ? null : rows.get(rows.size() - 1);
    }

    private static boolean bigger(Long candidate, Long previous) {
        return candidate != null && (previous == null || candidate > previous);
    }

    private static LocalDate originalDate(Lesson lesson, Map<Long, Lesson> lessons) {
        if (lesson == null) {
            return null;
        }
        if (lesson.getDeferredFromDate() != null) {
            return lesson.getDeferredFromDate();
        }
        String status = lesson.getStatus();
        if (LEAVE.equals(status)) {
            return lesson.getLessonDate();
        }
        boolean chain = DEFERRED_PENDING.equals(status) || DEFERRED_SCHEDULED.equals(status)
                || MAKEUP.equals(lesson.getOriginType());
        if (!chain) {
            return null;
        }
        Set<Long> seen = new HashSet<>();
        Long nextId = lesson.getOriginLessonId();
        while (nextId != null && seen.add(nextId)) {
            Lesson origin = lessons == null ? null : lessons.get(nextId);
            if (origin == null) {
                break;
            }
            if (origin.getDeferredFromDate() != null) {
                return origin.getDeferredFromDate();
            }
            if (origin.getLessonDate() != null) {
                return origin.getLessonDate();
            }
            nextId = origin.getOriginLessonId();
        }
        return null;
    }

    private record Resolved(String state, String type, String typeLabel, String detail,
                            OperationLogRow log, Long attachmentLogId) {
    }

    private final class Resolver {
        private final Map<Long, Lesson> lessons;
        private final Map<Long, List<OperationLogRow>> logsByLesson;
        private final Map<Long, List<OperationLogRow>> pauseLogsByStudent;
        private final Map<String, String> reasonLabels;
        private final Map<Long, Resolved> cache = new HashMap<>();
        private final Set<Long> visiting = new HashSet<>();

        private Resolver(Map<Long, Lesson> lessons, Map<Long, List<OperationLogRow>> logsByLesson,
                         Map<Long, List<OperationLogRow>> pauseLogsByStudent, Map<String, String> reasonLabels) {
            this.lessons = lessons;
            this.logsByLesson = logsByLesson;
            this.pauseLogsByStudent = pauseLogsByStudent;
            this.reasonLabels = reasonLabels;
        }

        private Resolved resolve(Long lessonId) {
            if (cache.containsKey(lessonId)) {
                return cache.get(lessonId);
            }
            Lesson lesson = lessons.get(lessonId);
            if (lesson == null || !visiting.add(lessonId)) {
                return none();
            }
            Resolved result;
            List<OperationLogRow> logs = logsByLesson.getOrDefault(lessonId, List.of());
            String status = lesson.getStatus();
            if (LEAVE.equals(status)) {
                result = fromLog(latest(logs, LEAVE_ACTIONS));
            } else if (PENDING.equals(status) && Boolean.TRUE.equals(lesson.getPausedPending())) {
                result = pauseReason(lesson, latest(logs, PAUSE_ACTIONS));
            } else if (DEFERRED_PENDING.equals(status) || DEFERRED_SCHEDULED.equals(status)) {
                OperationLogRow pauseLog = latest(logs, PAUSE_ACTIONS);
                if (pauseLog != null && pauseLog.getReasonType() != null) {
                    result = fromLog(pauseLog);
                } else if (lesson.getOriginLessonId() != null && lessons.containsKey(lesson.getOriginLessonId())) {
                    result = resolve(lesson.getOriginLessonId());
                } else {
                    result = pauseLegacyOnly(lesson, pauseLog);
                }
            } else if (MAKEUP.equals(lesson.getOriginType())
                    && lesson.getOriginLessonId() != null && lessons.containsKey(lesson.getOriginLessonId())) {
                result = resolve(lesson.getOriginLessonId());
            } else {
                result = none();
            }
            visiting.remove(lessonId);
            cache.put(lessonId, result);
            return result;
        }

        private Resolved pauseReason(Lesson lesson, OperationLogRow pauseLog) {
            if (pauseLog != null && pauseLog.getReasonType() != null) {
                return fromLog(pauseLog);
            }
            return pauseLegacyOnly(lesson, pauseLog);
        }

        /** 历史暂停记录：不能把“学生暂停，标记暂停待排”等自动留痕当原因，只回退到主记录的用户原始备注。 */
        private Resolved pauseLegacyOnly(Lesson lesson, OperationLogRow pauseLog) {
            List<OperationLogRow> pauseLogs = pauseLogsByStudent.getOrDefault(lesson.getStudentId(), List.of());
            OperationLogRow latestMain = null;
            for (int i = pauseLogs.size() - 1; i >= 0; i--) {
                OperationLogRow candidate = pauseLogs.get(i);
                if (latestMain == null) {
                    latestMain = candidate;
                }
                if (candidate.getReasonType() == null && hasText(candidate.getRemark())) {
                    return new Resolved("LEGACY", null, null, candidate.getRemark().trim(),
                            candidate, candidate.getId());
                }
            }
            OperationLogRow display = pauseLog != null ? pauseLog : latestMain;
            Long attachmentLogId = latestMain != null ? latestMain.getId()
                    : (pauseLog != null ? pauseLog.getId() : null);
            return new Resolved("MISSING", null, null, null, display, attachmentLogId);
        }

        private Resolved fromLog(OperationLogRow log) {
            if (log == null) {
                return new Resolved("MISSING", null, null, null, null, null);
            }
            if (log.getReasonType() != null) {
                Long attachmentLogId = log.getReasonSourceLogId() != null
                        ? log.getReasonSourceLogId() : log.getId();
                return new Resolved("STRUCTURED", log.getReasonType(),
                        reasonLabels.getOrDefault(log.getReasonType(), log.getReasonType()),
                        log.getReasonDetail(), log, attachmentLogId);
            }
            if (hasText(log.getRemark())) {
                return new Resolved("LEGACY", null, null, log.getRemark().trim(), log, log.getId());
            }
            return new Resolved("MISSING", null, null, null, log, log.getId());
        }

        private Resolved none() {
            return new Resolved("NONE", null, null, null, null, null);
        }
    }

    private static OperationLogRow latest(List<OperationLogRow> logs, Set<String> actions) {
        if (logs == null) {
            return null;
        }
        for (int i = logs.size() - 1; i >= 0; i--) {
            OperationLogRow row = logs.get(i);
            if (actions.contains(row.getAction())) {
                return row;
            }
        }
        return null;
    }

    private static boolean hasText(String text) {
        return text != null && !text.isBlank();
    }
}
