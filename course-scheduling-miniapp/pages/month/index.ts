/**
 * 月度页：单一 month 状态驱动「排课 / 实际上课」双视图（openspec design.md §5，tasks 5.1–5.3）。
 * 只读页：不含任何调课 / 取消 / 顺延写入口。
 * 排课列表分页 size≤100，经 utils/list-query 防竞态 + 翻页合并整月；
 * 实际上课经 fetchAttendance 一次取汇总 + 按学生明细（客户端按学生投影）。
 */
import { fetchAttendance, fetchMonthLessons } from '../../api/workbench';
import { fetchLessonNotes } from '../../api/lessons';
import { fetchSubjects } from '../../api/meta';
import { lessonIdsNeedingNote, mergeNoteIntoRows, statusBarSegments, StatusBarSegment } from './helpers';
import {
  createListQuery,
  ListQueryState,
  rejectQuery,
  resolveQuery,
  startQuery
} from '../../utils/list-query';
import {
  addMonths,
  attendanceMinutesText,
  countLessonStatus,
  currentMonth,
  formatYuan,
  groupAttendanceByStudent,
  groupLessonsByDate,
  lessonTagClass,
  monthLabel,
  reasonTextOf,
  shortDate,
  sumDeductionAmount
} from '../../utils/month-view';
import {
  AttendanceResult,
  Subject,
  WorkbenchLesson
} from '../../types/index';

/** 契约 §14.2：分页上限 100，整月超限按页合并，禁止一次 size=500 */
const SCHEDULE_PAGE_SIZE = 100;
/** 契约 §7.2.1：批量取课后记录单次上限 100 个课次 ID，超出按 100 分片请求 */
const NOTE_BATCH_SIZE = 100;
/** 翻页合并安全上限：31 天 × 每日最多几十节的兜底，避免异常 total 导致死循环 */
const MAX_SCHEDULE_PAGES = 12;

interface ScheduleRowView {
  id: number;
  time: string;
  studentName: string;
  subjectName: string;
  statusLabel: string;
  statusClass: string;
  isMakeup: boolean;
}

interface ScheduleGroupView {
  date: string;
  dateLabel: string;
  weekday: string;
  count: number;
  lessons: ScheduleRowView[];
}

interface SummaryView {
  attendedCount: number;
  totalCount: number;
  completedCount: number;
  partialCount: number;
  leaveCount: number;
  waitingCount: number;
  actualMinutes: number;
  deductionYuan: string;
}

interface AttendanceLessonRowView {
  key: string;
  dateLabel: string;
  timeText: string;
  status: string;
  statusLabel: string;
  statusClass: string;
  minutesText: string;
  reasonText: string;
  remark: string;
  /** 课后记录只读展开（tasks 5.3）：列表无正文，展开时按需拉课次详情（§7.2） */
  hasNote: boolean;
  noteText: string;
  noteLoading: boolean;
}

interface StudentView {
  studentId: number;
  studentName: string;
  attendedCount: number;
  completedCount: number;
  partialCount: number;
  leaveCount: number;
  pendingCount: number;
  actualMinutes: number;
  deductionYuan: string;
  expanded: boolean;
  lessons: AttendanceLessonRowView[];
}

Page({
  data: {
    month: '',
    monthLabel: '',
    /** 当前视图；月份切换两视图同步，视图切换只改展示（openspec design.md §5） */
    view: 'schedule' as 'schedule' | 'attendance',
    subjectNames: ['全部学科'],
    subjectIndex: 0,
    scheduleGroups: [] as ScheduleGroupView[],
    scheduleTotal: 0,
    scheduleLoading: false,
    scheduleError: false,
    summary: null as SummaryView | null,
    statusBars: [] as StatusBarSegment[],
    students: [] as StudentView[],
    attendanceLoading: false,
    attendanceError: false
  },

  // ---- 非渲染态 ----
  /** 月度排课查询状态机实例（独立于收费页） */
  scheduleState: createListQuery<WorkbenchLesson>('', SCHEDULE_PAGE_SIZE),
  subjects: [] as Subject[],
  /** 排课视图数据是否已按当前月份 + 学科加载 */
  scheduleLoadedKey: '',
  /** 实际上课视图数据是否已按当前月份加载 */
  attendanceLoadedMonth: '',
  /** 课后记录正文缓存：lessonId → 正文（空串=已拉取且无记录正文），跨月份复用防重复请求 */
  noteCache: {} as Record<number, string>,
  /** 在途详情请求标记：lessonId → true，防同课次并发重复请求 */
  noteInflight: {} as Record<number, boolean>,
  inited: false,

  onLoad() {
    const month = currentMonth();
    this.scheduleState = createListQuery<WorkbenchLesson>('', SCHEDULE_PAGE_SIZE);
    this.setData({ month, monthLabel: monthLabel(month) });
  },

  onShow() {
    if (this.inited) {
      return;
    }
    this.inited = true;
    this.loadSubjects();
    this.loadSchedule();
  },

  // ---------- 学科筛选 ----------

  loadSubjects() {
    fetchSubjects(true)
      .then((subjects) => {
        this.subjects = subjects;
        this.setData({ subjectNames: ['全部学科', ...subjects.map((subject) => subject.name)] });
      })
      .catch(() => {
        // 筛选器加载失败不影响列表展示，保持「全部学科」
      });
  },

  onSubjectChange(event: WechatMiniprogram.PickerChange) {
    const index = Number(event.detail.value);
    if (index === this.data.subjectIndex) {
      return;
    }
    this.setData({ subjectIndex: index });
    if (this.data.view === 'schedule') {
      this.loadSchedule();
    }
  },

  // ---------- 月份切换（两视图共用） ----------

  onPrevMonth() {
    this.changeMonth(addMonths(this.data.month, -1));
  },

  onNextMonth() {
    this.changeMonth(addMonths(this.data.month, 1));
  },

  onMonthChange(event: WechatMiniprogram.PickerChange) {
    const value = event.detail.value;
    if (typeof value === 'string' && value !== this.data.month) {
      this.changeMonth(value);
    }
  },

  changeMonth(month: string) {
    // 不重建查询状态：seq 需跨月连续递增，否则旧月份在途响应会因序号撞车把新月份列表覆盖回旧数据
    // （新条件的页码重置由 loadSchedule 的 startQuery(condition) 完成）
    this.scheduleLoadedKey = '';
    this.attendanceLoadedMonth = '';
    this.setData({
      month,
      monthLabel: monthLabel(month),
      scheduleGroups: [],
      scheduleTotal: 0,
      summary: null,
      statusBars: [],
      students: []
    });
    if (this.data.view === 'schedule') {
      this.loadSchedule();
    } else {
      this.loadAttendance();
    }
  },

  // ---------- 双视图切换 ----------

  onSwitchView(event: WechatMiniprogram.TouchEvent) {
    const view = event.currentTarget.dataset.view;
    if ((view !== 'schedule' && view !== 'attendance') || view === this.data.view) {
      return;
    }
    this.setData({ view });
    // 月份切换后两视图同步重置；切回某视图时若未加载过当前月份则补拉
    if (view === 'schedule') {
      if (this.scheduleLoadedKey !== this.scheduleConditionKey()) {
        this.loadSchedule();
      }
    } else if (this.attendanceLoadedMonth !== this.data.month) {
      this.loadAttendance();
    }
  },

  scheduleConditionKey(): string {
    const index = this.data.subjectIndex;
    const subjectId = index > 0 && this.subjects[index - 1] ? this.subjects[index - 1].id : undefined;
    return `${this.data.month}|${subjectId ?? 0}`;
  },

  // ---------- 排课视图（分页防竞态 + 翻页合并整月） ----------

  loadSchedule() {
    const key = this.scheduleConditionKey();
    const started = startQuery(this.scheduleState, { condition: key });
    this.scheduleState = started.state;
    this.scheduleLoadedKey = key;
    this.setData({ scheduleLoading: true, scheduleError: false });
    this.fetchSchedulePage(started.seq, started.page);
  },

  fetchSchedulePage(seq: number, page: number) {
    const [month] = this.scheduleConditionKey().split('|');
    const index = this.data.subjectIndex;
    const subjectId = index > 0 && this.subjects[index - 1] ? this.subjects[index - 1].id : undefined;
    fetchMonthLessons(month, subjectId, page, SCHEDULE_PAGE_SIZE)
      .then((result) => {
        const state = resolveQuery(this.scheduleState, seq, {
          list: result.lessons,
          total: result.total
        });
        this.scheduleState = state;
        if (seq !== state.seq) {
          return; // 过期响应：已被更新的请求取代，丢弃
        }
        if (state.hasMore && state.page < MAX_SCHEDULE_PAGES) {
          const next = startQuery(state, { append: true });
          this.scheduleState = next.state;
          this.fetchSchedulePage(next.seq, next.page);
          return;
        }
        this.applySchedule();
      })
      .catch(() => {
        const state = rejectQuery(this.scheduleState, seq);
        this.scheduleState = state;
        if (seq !== state.seq) {
          return; // 过期失败不影响已生效数据
        }
        this.setData({
          scheduleGroups: [],
          scheduleTotal: 0,
          scheduleLoading: false,
          scheduleError: true
        });
      });
  },

  applySchedule() {
    const groups: ScheduleGroupView[] = groupLessonsByDate(this.scheduleState.items).map((group) => ({
      date: group.date,
      dateLabel: group.dateLabel,
      weekday: group.weekday,
      count: group.count,
      lessons: group.lessons.map((lesson) => ({
        id: lesson.lessonId,
        time: `${lesson.slotStart}-${lesson.slotEnd}`,
        studentName: lesson.studentName,
        subjectName: lesson.subjectName,
        statusLabel: lesson.statusLabel,
        statusClass: lessonTagClass(lesson.status),
        isMakeup: lesson.isMakeup
      }))
    }));
    this.setData({
      scheduleGroups: groups,
      scheduleTotal: this.scheduleState.total,
      scheduleLoading: false
    });
  },

  // ---------- 实际上课视图（单请求，按学生投影） ----------

  loadAttendance() {
    const month = this.data.month;
    this.setData({ attendanceLoading: true, attendanceError: false });
    fetchAttendance(month)
      .then((result: AttendanceResult) => {
        if (month !== this.data.month) {
          return; // 响应回来时月份已切换，丢弃
        }
        this.attendanceLoadedMonth = month;
        this.applyAttendance(result);
      })
      .catch(() => {
        if (month !== this.data.month) {
          return;
        }
        this.attendanceLoadedMonth = '';
        this.setData({
          attendanceLoading: false,
          attendanceError: true,
          summary: null,
          statusBars: [],
          students: []
        });
      });
  },

  applyAttendance(result: AttendanceResult) {
    const summary = result.summary;
    const summaryView: SummaryView = {
      attendedCount: summary.attendedCount,
      totalCount:
        summary.completedCount +
        summary.partialCount +
        summary.leaveCount +
        summary.pausedPendingCount +
        summary.waitingCount,
      completedCount: summary.completedCount,
      partialCount: summary.partialCount,
      leaveCount: summary.leaveCount,
      waitingCount: summary.waitingCount,
      actualMinutes: summary.actualMinutes,
      deductionYuan: formatYuan(sumDeductionAmount(result.lessons))
    };

    const students: StudentView[] = groupAttendanceByStudent(result.lessons).map((student) => {
      const counts = countLessonStatus(student.lessons);
      return {
        studentId: student.studentId,
        studentName: student.studentName,
        attendedCount: student.attendedCount,
        completedCount: counts.completed,
        partialCount: counts.partial,
        leaveCount: counts.leave,
        pendingCount: counts.pending,
        actualMinutes: student.actualMinutes,
        deductionYuan: formatYuan(sumDeductionAmount(student.lessons)),
        expanded: false,
        lessons: student.lessons.map((item) => ({
          key: String(item.lesson.id),
          dateLabel: item.lesson.lessonDate ? shortDate(item.lesson.lessonDate) : '未排日期',
          timeText: `${item.lesson.slotStart}-${item.lesson.slotEnd}`,
          statusLabel: item.lesson.statusLabel,
          statusClass: lessonTagClass(item.lesson.status),
          minutesText: attendanceMinutesText(item),
          reasonText: reasonTextOf(item),
          remark: item.lesson.remark ?? '',
          // 正文缓存命中直接回填（切月重建行后无需重新请求）
          status: item.lesson.status,
          hasNote: item.lesson.hasNote,
          noteText: this.noteCache[item.lesson.id] ?? '',
          noteLoading: false
        }))
      };
    });

    this.setData({
      summary: summaryView,
      statusBars: statusBarSegments(summaryView),
      students,
      attendanceLoading: false
    });
  },

  onToggleStudent(event: WechatMiniprogram.TouchEvent) {
    const index = Number(event.currentTarget.dataset.index);
    if (index < 0 || index >= this.data.students.length) {
      return;
    }
    const students = this.data.students.slice();
    students[index] = { ...students[index], expanded: !students[index].expanded };
    this.setData({ students });
    if (students[index].expanded) {
      this.loadExpandedNotes(students[index].lessons);
    }
  },

  // ---------- 逐节课后记录只读展开（tasks 5.3，契约 §7.2） ----------

  /** 展开时对缺正文的已上课次先置 loading，再按需拉课次详情（缓存/inflight 去重） */
  loadExpandedNotes(rows: AttendanceLessonRowView[]) {
    const ids = lessonIdsNeedingNote(rows, this.noteCache);
    if (!ids.length) {
      return;
    }
    const idKeys = ids.map(String);
    const students = this.data.students.map((s) => ({
      ...s,
      lessons: s.lessons.map((row) =>
        idKeys.indexOf(row.key) !== -1 ? { ...row, noteLoading: true } : row
      )
    }));
    this.setData({ students });
    this.fetchNotes(ids);
  },

  /** 一次批量取回多节课后记录（契约 §7.2.1）：只请求未在途的课次，超 100 个分片并行，月份切换后的过期响应丢弃 */
  fetchNotes(ids: number[]) {
    const month = this.data.month;
    const pending = ids.filter((id) => !this.noteInflight[id]);
    if (!pending.length) {
      return;
    }
    pending.forEach((id) => {
      this.noteInflight[id] = true;
    });
    const chunks: number[][] = [];
    for (let i = 0; i < pending.length; i += NOTE_BATCH_SIZE) {
      chunks.push(pending.slice(i, i + NOTE_BATCH_SIZE));
    }
    Promise.all(chunks.map((chunk) => fetchLessonNotes(chunk)))
      .then((groups) => {
        const notes = groups.reduce<Awaited<ReturnType<typeof fetchLessonNotes>>>(
          (all, group) => all.concat(group),
          []
        );
        pending.forEach((id) => {
          delete this.noteInflight[id];
        });
        if (this.data.month !== month) {
          return; // 请求期间已切月，丢弃（缓存未写，回看可重试）
        }
        const textById: Record<number, string> = {};
        pending.forEach((id) => {
          textById[id] = '';
        });
        notes.forEach((n) => {
          if (textById[n.lessonId] !== undefined) {
            textById[n.lessonId] = n.content || '';
          }
        });
        let students = this.data.students;
        pending.forEach((id) => {
          const text = textById[id];
          this.noteCache[id] = text; // 空正文与无记录都缓存，避免重复请求
          students = mergeNoteIntoRows(students, id, text);
        });
        this.setData({ students });
      })
      .catch(() => {
        pending.forEach((id) => {
          delete this.noteInflight[id]; // 失败不缓存，再次展开可重试
        });
      });
  }
});
