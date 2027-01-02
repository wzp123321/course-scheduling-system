/**
 * 月度页 / 收费页纯函数 helpers（无 wx 依赖，可独立单测）。
 * 口径依据：
 * - openspec design.md §5：「月度」页单一月份状态驱动「排课 / 实际上课」双视图，「收费」页独立月份状态；
 * - docs/design/api-contract.md §16：金额单位「分」，前端负责分 → 元展示；
 * - 契约 §14.2 / §11.4：排课列表按日期分组；上课情况活课次为 PENDING / COMPLETED / PARTIAL，
 *   调课 / 作废 / 无日期顺延为留痕记录，不参与汇总折价。
 */
import { AttendanceLesson, Bill, BillStatus, StudentAttendance, WorkbenchLesson } from '../types/index';

const WEEKDAY_LABELS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'];

/** 月份加减：2026-12 + 1 = 2027-01；2027-01 - 1 = 2026-12；非法入参原样返回 */
export const addMonths = (month: string, delta: number): string => {
  const matched = /^(\d{4})-(\d{2})$/.exec(month);
  if (!matched) {
    return month;
  }
  const year = Number(matched[1]);
  const zeroBased = Number(matched[2]) - 1 + delta;
  const nextYear = year + Math.floor(zeroBased / 12);
  const nextMonth = ((zeroBased % 12) + 12) % 12 + 1;
  return `${nextYear}-${String(nextMonth).padStart(2, '0')}`;
};

/** 客户端当前自然月（服务端 month 缺省口径一致：YYYY-MM） */
export const currentMonth = (now: Date = new Date()): string => {
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
};

/** 月份展示：2026-12 → 2026年12月 */
export const monthLabel = (month: string): string => {
  const matched = /^(\d{4})-(\d{2})$/.exec(month);
  if (!matched) {
    return month;
  }
  return `${matched[1]}年${Number(matched[2])}月`;
};

const parseDate = (date: string): Date | null => {
  const matched = /^(\d{4})-(\d{2})-(\d{2})/.exec(date);
  if (!matched) {
    return null;
  }
  return new Date(Number(matched[1]), Number(matched[2]) - 1, Number(matched[3]));
};

/** 日期短展示：2026-12-05 → 12月5日（非法返回原串） */
export const shortDate = (date: string): string => {
  const parsed = parseDate(date);
  if (!parsed) {
    return date;
  }
  return `${parsed.getMonth() + 1}月${parsed.getDate()}日`;
};

/** 星期展示：2026-12-31 → 周四（非法返回空串） */
export const weekdayOf = (date: string): string => {
  const parsed = parseDate(date);
  if (!parsed) {
    return '';
  }
  return WEEKDAY_LABELS[parsed.getDay()];
};

/** 金额展示：分 → 元字符串，去掉无意义的 0（12300 → "123"，12350 → "123.5"，12345 → "123.45"） */
export const formatYuan = (fen: number): string => {
  const yuan = Math.round(fen) / 100;
  return yuan.toFixed(2).replace(/\.00$/, '').replace(/(\.\d)0$/, '$1');
};

// ---------- 月度 · 排课视图 ----------

export interface LessonDateGroup {
  date: string;
  dateLabel: string;
  weekday: string;
  count: number;
  lessons: WorkbenchLesson[];
}

/** 按日期分组整月课次（服务端已按 lessonDate ASC, slotStart ASC 排序，保持组内顺序） */
export const groupLessonsByDate = (lessons: WorkbenchLesson[]): LessonDateGroup[] => {
  const groups: LessonDateGroup[] = [];
  const groupByDate = new Map<string, LessonDateGroup>();
  for (const lesson of lessons) {
    const date = lesson.lessonDate ?? '';
    let group = groupByDate.get(date);
    if (!group) {
      group = {
        date,
        dateLabel: date ? shortDate(date) : '未排日期',
        weekday: date ? weekdayOf(date) : '',
        count: 0,
        lessons: []
      };
      groupByDate.set(date, group);
      groups.push(group);
    }
    group.lessons.push(lesson);
    group.count += 1;
  }
  return groups;
};

/** 课次状态 → 标签样式类（状态文案来自服务端 statusLabel，此处只定样式） */
export const lessonTagClass = (status: string): string => {
  switch (status) {
    case 'COMPLETED':
      return 'tag-success';
    case 'PARTIAL':
    case 'DEFERRED_PENDING':
    case 'DEFERRED_SCHEDULED':
      return 'tag-warning';
    case 'PENDING':
      return 'tag-primary';
    default:
      // LEAVE / RESCHEDULED / CANCELLED / PAUSED_PENDING
      return 'tag-plain';
  }
};

// ---------- 月度 · 实际上课视图 ----------

export interface LessonStatusCounts {
  completed: number;
  partial: number;
  leave: number;
  pending: number;
}

/** 逐节状态计数（与契约 §11.4 summary 口径一致：普通 PENDING 单列待上，调课 / 作废不计数） */
export const countLessonStatus = (lessons: AttendanceLesson[]): LessonStatusCounts => {
  const counts: LessonStatusCounts = { completed: 0, partial: 0, leave: 0, pending: 0 };
  for (const item of lessons) {
    const status = item.lesson.status;
    if (status === 'COMPLETED') {
      counts.completed += 1;
    } else if (status === 'PARTIAL') {
      counts.partial += 1;
    } else if (status === 'LEAVE') {
      counts.leave += 1;
    } else if (status === 'PENDING') {
      counts.pending += 1;
    }
  }
  return counts;
};

/** 按学生聚合实际上课明细（客户端投影，types/index.ts StudentAttendance 契约） */
export const groupAttendanceByStudent = (lessons: AttendanceLesson[]): StudentAttendance[] => {
  const studentByMap = new Map<number, StudentAttendance>();
  for (const item of lessons) {
    const lesson = item.lesson;
    let student = studentByMap.get(lesson.studentId);
    if (!student) {
      student = {
        studentId: lesson.studentId,
        studentName: lesson.studentName,
        lessons: [],
        attendedCount: 0,
        leaveCount: 0,
        actualMinutes: 0
      };
      studentByMap.set(lesson.studentId, student);
    }
    student.lessons.push(item);
    if (lesson.status === 'COMPLETED' || lesson.status === 'PARTIAL') {
      student.attendedCount += 1;
    }
    if (lesson.status === 'LEAVE') {
      student.leaveCount += 1;
    }
    student.actualMinutes += lesson.actualMinutes ?? 0;
  }
  return Array.from(studentByMap.values());
};

/** 活课次少上折价合计（分）：调课 / 作废等留痕记录不计入 */
export const sumDeductionAmount = (lessons: AttendanceLesson[]): number => {
  let total = 0;
  for (const item of lessons) {
    const status = item.lesson.status;
    if (status === 'COMPLETED' || status === 'PARTIAL' || status === 'PENDING') {
      total += item.lesson.deductionAmount ?? 0;
    }
  }
  return total;
};

/** 逐节实上 / 计划分钟展示：待上与请假无实上时长，展示 — */
export const attendanceMinutesText = (item: AttendanceLesson): string => {
  const lesson = item.lesson;
  if (lesson.status === 'PENDING' || lesson.status === 'LEAVE') {
    return '—';
  }
  return `${lesson.actualMinutes ?? 0} / ${lesson.plannedMinutes} 分钟`;
};

/** 原因展示文本：NONE 不展示；MISSING 提示未填；STRUCTURED / LEGACY 拼类目与说明 */
export const reasonTextOf = (item: AttendanceLesson): string => {
  const reason = item.reason;
  if (!reason) {
    return '';
  }
  if (reason.state === 'NONE') {
    return '';
  }
  if (reason.state === 'MISSING') {
    return '原因未填';
  }
  const typeText = reason.typeLabel ? `${reason.typeLabel}` : '';
  const detailText = reason.detail ?? '';
  if (typeText && detailText) {
    return `${typeText}：${detailText}`;
  }
  return typeText || detailText;
};

// ---------- 收费页 ----------

export const sumPaidAmount = (bills: Bill[]): number => {
  return bills.reduce((sum, bill) => (bill.status === 'PAID' ? sum + bill.totalAmount : sum), 0);
};

export const countBillsByStatus = (bills: Bill[]): { paidCount: number; unpaidCount: number } => {
  let paidCount = 0;
  let unpaidCount = 0;
  for (const bill of bills) {
    if (bill.status === 'PAID') {
      paidCount += 1;
    } else if (bill.status === 'UNPAID') {
      unpaidCount += 1;
    }
  }
  return { paidCount, unpaidCount };
};

/** 收费状态筛选过滤（纯函数；列表查询同时支持服务端 status 参数，此处用于本地投影） */
export const filterBillsByStatus = (bills: Bill[], status: BillStatus | 'ALL'): Bill[] => {
  if (status === 'ALL') {
    return bills;
  }
  return bills.filter((bill) => bill.status === status);
};

/** 收费状态 → 标签样式类 */
export const billTagClass = (status: BillStatus): string => {
  if (status === 'PAID') {
    return 'tag-success';
  }
  return status === 'UNPAID' ? 'tag-primary' : 'tag-plain';
};
