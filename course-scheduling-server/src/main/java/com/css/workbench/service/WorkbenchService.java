package com.css.workbench.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.css.billing.entity.Bill;
import com.css.billing.entity.BillItem;
import com.css.billing.entity.RefundPending;
import com.css.billing.mapper.BillItemMapper;
import com.css.billing.mapper.BillMapper;
import com.css.billing.mapper.RefundPendingMapper;
import com.css.billing.vo.RefundPendingVO;
import com.css.common.enums.BillItemType;
import com.css.common.enums.BillStatus;
import com.css.common.enums.LessonOriginType;
import com.css.common.enums.LessonStatus;
import com.css.common.enums.LessonStatusView;
import com.css.common.enums.RefundPendingStatus;
import com.css.common.enums.StudentStatus;
import com.css.common.util.DateTimeUtil;
import com.css.common.util.MonthUtil;
import com.css.common.web.BizException;
import com.css.common.web.PageResult;
import com.css.lesson.entity.Lesson;
import com.css.lesson.mapper.LessonListQuery;
import com.css.lesson.mapper.LessonListRow;
import com.css.lesson.mapper.LessonMapper;
import com.css.lesson.service.LessonQuery;
import com.css.student.entity.Course;
import com.css.student.entity.Student;
import com.css.student.entity.StudentPrice;
import com.css.student.dto.StudentQuery;
import com.css.student.mapper.CourseMapper;
import com.css.student.mapper.StudentMapper;
import com.css.student.mapper.StudentPriceMapper;
import com.css.student.service.StudentService;
import com.css.student.vo.StudentListItemVO;
import com.css.subject.entity.Subject;
import com.css.subject.mapper.SubjectMapper;
import com.css.workbench.vo.WorkbenchLessonListVO;
import com.css.workbench.vo.WorkbenchLessonVO;
import com.css.workbench.vo.WorkbenchMissedVO;
import com.css.workbench.vo.WorkbenchMonthSummaryVO;
import com.css.workbench.vo.WorkbenchOverviewVO;
import com.css.workbench.vo.WorkbenchStatsVO;
import com.css.workbench.vo.WorkbenchStudentVO;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 工作台查询（tasks 7.3 / api-contract.md §14 / backend-design §3.9）。
 * 全部为只读查询；身份只取 teacherId，所有查询带 teacher_id 隔离；日期与月份取服务端东八区。
 */
@Service
public class WorkbenchService {

    /** 今日课表 / 本月排课 / 上月漏点统一排序：日期 ASC、时段开始 ASC、id ASC。 */
    private static final Comparator<WorkbenchLessonVO> LESSON_ORDER =
            Comparator.comparing(WorkbenchLessonVO::lessonDate, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(WorkbenchLessonVO::slotStart, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(WorkbenchLessonVO::lessonId, Comparator.nullsLast(Comparator.naturalOrder()));

    private final LessonMapper lessonMapper;
    private final RefundPendingMapper refundPendingMapper;
    private final CourseMapper courseMapper;
    private final StudentMapper studentMapper;
    private final SubjectMapper subjectMapper;
    private final BillMapper billMapper;
    private final BillItemMapper billItemMapper;
    private final StudentPriceMapper studentPriceMapper;
    private final StudentService studentService;

    public WorkbenchService(LessonMapper lessonMapper, RefundPendingMapper refundPendingMapper,
                            CourseMapper courseMapper, StudentMapper studentMapper, SubjectMapper subjectMapper,
                            BillMapper billMapper, BillItemMapper billItemMapper,
                            StudentPriceMapper studentPriceMapper, StudentService studentService) {
        this.lessonMapper = lessonMapper;
        this.refundPendingMapper = refundPendingMapper;
        this.courseMapper = courseMapper;
        this.studentMapper = studentMapper;
        this.subjectMapper = subjectMapper;
        this.billMapper = billMapper;
        this.billItemMapper = billItemMapper;
        this.studentPriceMapper = studentPriceMapper;
        this.studentService = studentService;
    }

    // ------------------------------------------------------------------ 月度小结 / 学生目录

    /**
     * 月度小结（GET /api/workbench/month-summary）：month 默认服务端当月。
     * 已上（TAUGHT，含 PARTIAL）/已排（LIVE）按 lesson_date 所在自然月归属；
     * 实收按 PAID 账单的 paid_date 所在自然月归属，均只统计当前教师。
     * 课次与账单各一次范围查询后在内存按月累加（近 6 个月），trend 固定 6 项、月份升序且含所选月。
     */
    public WorkbenchMonthSummaryVO monthSummary(Long teacherId, YearMonth month) {
        YearMonth targetMonth = month == null ? DateTimeUtil.currentMonth() : month;
        YearMonth firstMonth = targetMonth.minusMonths(5);
        LocalDate rangeStart = firstMonth.atDay(1);
        LocalDate rangeEnd = targetMonth.atEndOfMonth();

        Map<YearMonth, LessonMonthCounts> lessonCounts = new HashMap<>();
        List<Lesson> lessons = lessonMapper.selectList(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .ge(Lesson::getLessonDate, rangeStart)
                .le(Lesson::getLessonDate, rangeEnd)
                .in(Lesson::getStatus, LessonQuery.LIVE));
        for (Lesson lesson : lessons) {
            if (lesson.getLessonDate() == null) {
                continue;
            }
            YearMonth lessonMonth = YearMonth.from(lesson.getLessonDate());
            LessonMonthCounts counts = lessonCounts.computeIfAbsent(lessonMonth, key -> new LessonMonthCounts());
            counts.scheduled++;
            if (LessonQuery.isTaught(lesson.getStatus())) {
                counts.taught++;
            }
            if (LessonStatus.PARTIAL.getCode().equals(lesson.getStatus())) {
                counts.partial++;
            }
        }

        Map<YearMonth, Long> receivedAmounts = new HashMap<>();
        Map<YearMonth, Integer> receivedCounts = new HashMap<>();
        List<Bill> paidBills = billMapper.selectList(new LambdaQueryWrapper<Bill>()
                .eq(Bill::getTeacherId, teacherId)
                .eq(Bill::getStatus, BillStatus.PAID.getCode())
                .ge(Bill::getPaidDate, rangeStart)
                .le(Bill::getPaidDate, rangeEnd));
        for (Bill bill : paidBills) {
            if (bill.getPaidDate() == null) {
                continue;
            }
            YearMonth paidMonth = YearMonth.from(bill.getPaidDate());
            receivedAmounts.merge(paidMonth, bill.getTotalAmount() == null ? 0L : bill.getTotalAmount(), Long::sum);
            receivedCounts.merge(paidMonth, 1, Integer::sum);
        }

        List<WorkbenchMonthSummaryVO.TrendVO> trend = new ArrayList<>(6);
        for (int i = 5; i >= 0; i--) {
            YearMonth trendMonth = targetMonth.minusMonths(i);
            LessonMonthCounts counts = lessonCounts.getOrDefault(trendMonth, new LessonMonthCounts());
            trend.add(new WorkbenchMonthSummaryVO.TrendVO(MonthUtil.format(trendMonth), counts.taught,
                    receivedAmounts.getOrDefault(trendMonth, 0L)));
        }
        LessonMonthCounts targetCounts = lessonCounts.getOrDefault(targetMonth, new LessonMonthCounts());
        return new WorkbenchMonthSummaryVO(MonthUtil.format(targetMonth), targetCounts.taught,
                targetCounts.scheduled, targetCounts.partial,
                receivedAmounts.getOrDefault(targetMonth, 0L),
                receivedCounts.getOrDefault(targetMonth, 0), trend);
    }

    /**
     * 工作台学生精简目录（GET /api/workbench/students）：分页/关键字/状态沿用 StudentService.page
     * （teacherId 隔离、40001 校验、PageResult 外壳不变）；逐生补充当前教师名下最近一次已上课次，
     * 仅取 lesson_date ≤ 服务端今天且 status ∈ TAUGHT，按 lessonDate DESC、slotStart DESC、id DESC 取 1 条。
     */
    public PageResult<WorkbenchStudentVO> students(Long teacherId, String keyword, String status, int page, int size) {
        PageResult<StudentListItemVO> source = studentService.page(teacherId,
                new StudentQuery(keyword, null, status, page, size));
        LocalDate today = DateTimeUtil.today();
        List<WorkbenchStudentVO> list = new ArrayList<>(source.list().size());
        for (StudentListItemVO item : source.list()) {
            Lesson lastLesson = lastTaughtLesson(teacherId, item.id(), today);
            String lastLessonStatus = lastLesson == null ? null : lastLesson.getStatus();
            list.add(new WorkbenchStudentVO(item.id(), item.name(), item.status(), item.statusLabel(),
                    item.prices(),
                    lastLesson == null ? null : lastLesson.getLessonDate(),
                    lastLessonStatus,
                    LessonStatusView.labelOf(lastLessonStatus, false)));
        }
        return PageResult.of(list, source.total(), source.page(), source.size());
    }

    private Lesson lastTaughtLesson(Long teacherId, Long studentId, LocalDate today) {
        return lessonMapper.selectOne(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStudentId, studentId)
                .le(Lesson::getLessonDate, today)
                .in(Lesson::getStatus, LessonQuery.TAUGHT)
                .orderByDesc(Lesson::getLessonDate)
                .orderByDesc(Lesson::getSlotStart)
                .orderByDesc(Lesson::getId)
                .last("LIMIT 1"));
    }

    // ------------------------------------------------------------------ 14.1 概览

    /**
     * 工作台概览：date 默认服务端今天，month 默认 date 所在月。
     * 顶部指标严格按 §14.1：todayLessonCount=todayLessons.size()；
     * monthPendingCount=月内 ≤ date 且未暂停 PENDING；todoCount=PENDING 未挂账退款；
     * missedCount=month 上一自然月内未暂停 PENDING。
     */
    public WorkbenchOverviewVO overview(Long teacherId, LocalDate date, YearMonth month) {
        LocalDate serverToday = DateTimeUtil.today();
        YearMonth currentMonth = YearMonth.from(serverToday);
        LocalDate targetDate = date == null ? serverToday : date;
        YearMonth targetMonth = month == null ? YearMonth.from(targetDate) : month;

        // 今日课表：全部学科、有日期活记录（含暂停待排）
        LessonListQuery todayQuery = baseQuery(teacherId);
        todayQuery.setStartDate(targetDate);
        todayQuery.setEndDate(targetDate);
        todayQuery.setLiveOnly(true);
        todayQuery.setLiveStatuses(LessonQuery.DATED_ACTIVE);
        List<WorkbenchLessonVO> todayLessons = toLessonVOs(selectRows(todayQuery), serverToday, currentMonth);
        todayLessons.sort(LESSON_ORDER);

        // 本月待点完成数：月内、日期不晚于 date、PENDING 且未暂停
        LessonListQuery pendingQuery = baseQuery(teacherId);
        pendingQuery.setMonthStart(targetMonth.atDay(1));
        pendingQuery.setMonthEnd(targetMonth.atEndOfMonth());
        pendingQuery.setStatusCode(LessonStatus.PENDING.getCode());
        long monthPendingCount = selectRows(pendingQuery).stream()
                .filter(row -> !Boolean.TRUE.equals(row.getPausedPending()))
                .filter(row -> row.getLessonDate() != null && !row.getLessonDate().isAfter(targetDate))
                .count();

        List<RefundPendingVO> todos = todos(teacherId);
        List<WorkbenchLessonVO> missed = missedLessonVOs(teacherId, targetMonth.minusMonths(1), currentMonth);
        LocalDate legacyBefore = currentMonth.minusMonths(1).atDay(1);
        long legacyPendingCount = lessonMapper.selectCount(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStatus, LessonStatus.PENDING.getCode())
                .eq(Lesson::getPausedPending, false)
                .lt(Lesson::getLessonDate, legacyBefore));
        long deferredPendingCount = lessonMapper.selectCount(new LambdaQueryWrapper<Lesson>()
                .eq(Lesson::getTeacherId, teacherId)
                .eq(Lesson::getStatus, LessonStatus.DEFERRED_PENDING.getCode()));
        List<Long> ownedStudentIds = courseMapper.selectList(new LambdaQueryWrapper<Course>()
                        .eq(Course::getTeacherId, teacherId)
                        .select(Course::getStudentId))
                .stream().map(Course::getStudentId).distinct().toList();
        long pausedStudentCount = ownedStudentIds.isEmpty() ? 0
                : studentMapper.selectCount(new LambdaQueryWrapper<Student>()
                .in(Student::getId, ownedStudentIds)
                .eq(Student::getStatus, StudentStatus.PAUSED.getCode()));

        WorkbenchStatsVO stats = new WorkbenchStatsVO(
                todayLessons.size(), toInt(monthPendingCount), todos.size(), missed.size(),
                toInt(legacyPendingCount), toInt(deferredPendingCount), toInt(pausedStudentCount));
        return new WorkbenchOverviewVO(targetDate.toString(), MonthUtil.format(targetMonth),
                stats, todayLessons, todos);
    }

    // ------------------------------------------------------------------ 14.2 本月排课

    /**
     * 本月排课：默认服务端当月；subjectId 可选（来自学科字典传参）；
     * includeDead=false 仅有日期活记录，true 额外包含有日期留痕记录（顺延待排无日期自然排除）。
     */
    public WorkbenchLessonListVO monthLessons(Long teacherId, YearMonth month, Long subjectId, boolean includeDead) {
        YearMonth targetMonth = month == null ? DateTimeUtil.currentMonth() : month;
        List<WorkbenchLessonVO> lessons = monthLessonVOs(teacherId, targetMonth, subjectId, includeDead);
        return new WorkbenchLessonListVO(MonthUtil.format(targetMonth), subjectId, lessons.size(), lessons);
    }

    /** 工作台本月排课分页：排序后切片，weeklyCounts 基于整月结果统计，不受翻页影响。 */
    public WorkbenchLessonListVO monthLessonsPage(Long teacherId, YearMonth month, Long subjectId,
                                                  boolean includeDead, int page, int size) {
        validatePage(page, size);
        YearMonth targetMonth = month == null ? DateTimeUtil.currentMonth() : month;
        List<WorkbenchLessonVO> lessons = monthLessonVOs(teacherId, targetMonth, subjectId, includeDead);
        return new WorkbenchLessonListVO(MonthUtil.format(targetMonth), subjectId, lessons.size(),
                pageSlice(lessons, page, size), page, size,
                WorkbenchLessonListVO.weeklyCountsOf(lessons));
    }

    private List<WorkbenchLessonVO> monthLessonVOs(Long teacherId, YearMonth targetMonth,
                                                   Long subjectId, boolean includeDead) {
        LessonListQuery query = baseQuery(teacherId);
        query.setMonthStart(targetMonth.atDay(1));
        query.setMonthEnd(targetMonth.atEndOfMonth());
        query.setSubjectId(subjectId);
        if (!includeDead) {
            query.setLiveOnly(true);
            query.setLiveStatuses(LessonQuery.DATED_ACTIVE);
        }
        List<WorkbenchLessonVO> lessons = toLessonVOs(selectRows(query), DateTimeUtil.today(), DateTimeUtil.currentMonth());
        lessons.sort(LESSON_ORDER);
        return lessons;
    }

    // ------------------------------------------------------------------ 14.3 上月漏点

    /**
     * 上月漏点：默认服务端上一自然月；month 必须早于服务端当前月，否则空列表。
     * 仅 PENDING 且未暂停；补点后不再出现。
     */
    public WorkbenchMissedVO missedLessons(Long teacherId, YearMonth month) {
        YearMonth currentMonth = DateTimeUtil.currentMonth();
        YearMonth targetMonth = month == null ? currentMonth.minusMonths(1) : month;
        if (!targetMonth.isBefore(currentMonth)) {
            return new WorkbenchMissedVO(MonthUtil.format(targetMonth), 0, List.of());
        }
        List<WorkbenchLessonVO> lessons = missedLessonVOs(teacherId, targetMonth, currentMonth);
        return new WorkbenchMissedVO(MonthUtil.format(targetMonth), lessons.size(), lessons);
    }

    /** 上月漏点分页：排序后切片，total 为筛选后总条数。 */
    public WorkbenchMissedVO missedLessonsPage(Long teacherId, YearMonth month, int page, int size) {
        validatePage(page, size);
        YearMonth currentMonth = DateTimeUtil.currentMonth();
        YearMonth targetMonth = month == null ? currentMonth.minusMonths(1) : month;
        if (!targetMonth.isBefore(currentMonth)) {
            return new WorkbenchMissedVO(MonthUtil.format(targetMonth), 0, List.of(), page, size);
        }
        List<WorkbenchLessonVO> lessons = missedLessonVOs(teacherId, targetMonth, currentMonth);
        return new WorkbenchMissedVO(MonthUtil.format(targetMonth), lessons.size(),
                pageSlice(lessons, page, size), page, size);
    }

    private static void validatePage(int page, int size) {
        if (page < 1) {
            throw BizException.param("page", "页码必须大于等于 1");
        }
        if (size < 1 || size > 100) {
            throw BizException.param("size", "每页条数必须在 1 到 100 之间");
        }
    }

    private static List<WorkbenchLessonVO> pageSlice(List<WorkbenchLessonVO> lessons, int page, int size) {
        int start = (page - 1) * size;
        if (lessons.isEmpty() || start >= lessons.size()) {
            return List.of();
        }
        return List.copyOf(lessons.subList(start, Math.min(start + size, lessons.size())));
    }

    // ------------------------------------------------------------------ 内部

    /** 待办：全部 PENDING 未挂账退款，id DESC，跨月不消失（无月份过滤）。 */
    private List<RefundPendingVO> todos(Long teacherId) {
        List<RefundPending> pendings = refundPendingMapper.selectList(new LambdaQueryWrapper<RefundPending>()
                .eq(RefundPending::getTeacherId, teacherId)
                .eq(RefundPending::getStatus, RefundPendingStatus.PENDING.getCode())
                .orderByDesc(RefundPending::getId));
        return pendings.stream().map(this::toRefundPendingVO).toList();
    }

    private List<WorkbenchLessonVO> missedLessonVOs(Long teacherId, YearMonth month, YearMonth currentMonth) {
        LessonListQuery query = baseQuery(teacherId);
        query.setMonthStart(month.atDay(1));
        query.setMonthEnd(month.atEndOfMonth());
        query.setStatusCode(LessonStatus.PENDING.getCode());
        List<WorkbenchLessonVO> lessons = toLessonVOs(selectRows(query), DateTimeUtil.today(), currentMonth).stream()
                .filter(lesson -> !lesson.pausedPending())
                .toList();
        List<WorkbenchLessonVO> sorted = new ArrayList<>(lessons);
        sorted.sort(LESSON_ORDER);
        return sorted;
    }

    private List<LessonListRow> selectRows(LessonListQuery query) {
        List<LessonListRow> rows = lessonMapper.selectRows(query);
        return rows == null ? List.of() : rows;
    }

    private static LessonListQuery baseQuery(Long teacherId) {
        LessonListQuery query = new LessonListQuery();
        query.setTeacherId(teacherId);
        return query;
    }

    /** 返回可变列表，供 overview / monthLessons 原地按 LESSON_ORDER 排序。 */
    private List<WorkbenchLessonVO> toLessonVOs(List<LessonListRow> rows, LocalDate serverToday, YearMonth currentMonth) {
        Map<String, Integer> prices = resolveUnitPrices(rows);
        return new ArrayList<>(rows.stream()
                .map(row -> toLessonVO(row, serverToday, currentMonth, prices.get(priceKey(row))))
                .toList());
    }

    /**
     * 折价单价快照 P（与 LessonTransitionRules.resolveDeductionUnitPrice 同一规则，取不到返回 null）：
     * billId 非空取收费单该学科明细行单价（优先 NORMAL），否则取学生当前该学科单价。
     * 批量查询避免逐条查库：收费单明细按 billId IN 一次取回，学生单价按 studentId IN 一次取回。
     */
    private Map<String, Integer> resolveUnitPrices(List<LessonListRow> rows) {
        Map<String, Integer> prices = new HashMap<>();
        List<Long> billIds = new ArrayList<>();
        List<Long> studentIds = new ArrayList<>();
        for (LessonListRow row : rows) {
            if (row.getSubjectId() == null) {
                continue;
            }
            if (row.getBillId() != null) {
                if (!billIds.contains(row.getBillId())) {
                    billIds.add(row.getBillId());
                }
            } else if (row.getStudentId() != null && !studentIds.contains(row.getStudentId())) {
                studentIds.add(row.getStudentId());
            }
        }
        if (!billIds.isEmpty()) {
            Map<String, Boolean> normalChosen = new HashMap<>();
            List<BillItem> items = billItemMapper.selectList(new LambdaQueryWrapper<BillItem>()
                    .in(BillItem::getBillId, billIds)
                    .orderByAsc(BillItem::getId));
            for (BillItem item : items) {
                if (item.getBillId() == null || item.getSubjectId() == null || item.getUnitPrice() == null) {
                    continue;
                }
                String key = "B:" + item.getBillId() + ":" + item.getSubjectId();
                boolean normal = BillItemType.NORMAL.getCode().equals(item.getItemType());
                if (!prices.containsKey(key) || (normal && !Boolean.TRUE.equals(normalChosen.get(key)))) {
                    prices.put(key, item.getUnitPrice());
                    normalChosen.put(key, normal);
                }
            }
        }
        if (!studentIds.isEmpty()) {
            List<StudentPrice> studentPrices = studentPriceMapper.selectList(new LambdaQueryWrapper<StudentPrice>()
                    .in(StudentPrice::getStudentId, studentIds));
            for (StudentPrice price : studentPrices) {
                if (price.getStudentId() == null || price.getSubjectId() == null || price.getUnitPrice() == null) {
                    continue;
                }
                prices.put("S:" + price.getStudentId() + ":" + price.getSubjectId(), price.getUnitPrice());
            }
        }
        return prices;
    }

    private static String priceKey(LessonListRow row) {
        if (row.getSubjectId() == null) {
            return "";
        }
        return row.getBillId() != null
                ? "B:" + row.getBillId() + ":" + row.getSubjectId()
                : "S:" + row.getStudentId() + ":" + row.getSubjectId();
    }

    private WorkbenchLessonVO toLessonVO(LessonListRow row, LocalDate serverToday, YearMonth currentMonth,
                                         Integer unitPrice) {
        boolean paused = Boolean.TRUE.equals(row.getPausedPending());
        String status = row.getStatus();
        return new WorkbenchLessonVO(
                row.getId(),
                row.getStudentId(),
                row.getStudentName(),
                row.getSubjectId(),
                row.getSubjectName(),
                row.getLessonDate(),
                row.getSlotName(),
                row.getSlotStart(),
                row.getSlotEnd(),
                row.getPlannedMinutes(),
                row.getActualMinutes(),
                row.getShortMinutes() == null ? 0 : row.getShortMinutes(),
                status,
                LessonStatusView.labelOf(status, paused),
                paused,
                LessonOriginType.MAKEUP.getCode().equals(row.getOriginType()),
                row.getBillId(),
                isOperable(status, paused, row.getLessonDate(), serverToday, currentMonth),
                unitPrice);
    }

    /**
     * 服务端可操作性判定（backend-design §4.3，仅展示用）：
     * PENDING 且未暂停；本月内且日期 ≤ 今天，或上月（漏点入口放行）；其余（未来/更早）只读。
     */
    private boolean isOperable(String status, boolean paused, LocalDate lessonDate,
                               LocalDate serverToday, YearMonth currentMonth) {
        if (!LessonStatus.PENDING.getCode().equals(status) || paused || lessonDate == null) {
            return false;
        }
        YearMonth month = YearMonth.from(lessonDate);
        return (month.equals(currentMonth) && !lessonDate.isAfter(serverToday))
                || month.equals(currentMonth.minusMonths(1));
    }

    private RefundPendingVO toRefundPendingVO(RefundPending pending) {
        Lesson lesson = lessonMapper.selectById(pending.getSourceLessonId());
        Long subjectId = null;
        if (lesson != null && lesson.getCourseId() != null) {
            Course course = courseMapper.selectById(lesson.getCourseId());
            subjectId = course == null ? null : course.getSubjectId();
        }
        return new RefundPendingVO(
                pending.getId(),
                pending.getStudentId(),
                studentName(pending.getStudentId()),
                pending.getSourceLessonId(),
                pending.getSourceMonth(),
                lesson == null ? null : lesson.getLessonDate(),
                subjectId,
                subjectName(subjectId),
                lesson == null ? null : lesson.getShortMinutes(),
                lesson == null ? null : lesson.getPlannedMinutes(),
                pending.getAmount(),
                pending.getStatus(),
                RefundPendingStatus.labelOf(pending.getStatus()),
                pending.getProcessedAt(),
                pending.getRemark() == null ? "" : pending.getRemark(),
                pending.getCreatedAt());
    }

    private String studentName(Long studentId) {
        if (studentId == null) {
            return null;
        }
        Student student = studentMapper.selectById(studentId);
        return student == null ? null : student.getName();
    }

    private String subjectName(Long subjectId) {
        if (subjectId == null) {
            return null;
        }
        Subject subject = subjectMapper.selectById(subjectId);
        return subject == null ? null : subject.getName();
    }

    private static int toInt(long value) {
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) value;
    }

    /** 月度小结逐月课次累加器：已上、已排、部分上课。 */
    private static final class LessonMonthCounts {
        private int taught;
        private int scheduled;
        private int partial;
    }
}
