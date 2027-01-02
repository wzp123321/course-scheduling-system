/**
 * 月度页 / 收费页纯函数 helpers 单测（utils/month-view.ts）。
 * 覆盖：月份增减、日期格式化、按日期分组、按学生聚合、状态计数、
 * 少上折价合计、原因文本、实上分钟展示、状态样式类、
 * 已收合计 / 状态筛选、金额分转元展示。
 */
import {
  addMonths,
  attendanceMinutesText,
  billTagClass,
  countBillsByStatus,
  countLessonStatus,
  currentMonth,
  filterBillsByStatus,
  formatYuan,
  groupAttendanceByStudent,
  groupLessonsByDate,
  lessonTagClass,
  monthLabel,
  reasonTextOf,
  shortDate,
  sumDeductionAmount,
  sumPaidAmount,
  weekdayOf
} from '../utils/month-view';
import { AttendanceLesson, Bill, Lesson, WorkbenchLesson } from '../types/index';

const workbenchOf = (overrides: Partial<WorkbenchLesson>): WorkbenchLesson => {
  return {
    lessonId: 1,
    studentId: 1,
    studentName: '张伟',
    subjectId: 1,
    subjectName: '数学',
    lessonDate: '2026-12-05',
    slotName: '第一段',
    slotStart: '09:00',
    slotEnd: '10:30',
    plannedMinutes: 90,
    actualMinutes: null,
    shortMinutes: 0,
    status: 'COMPLETED',
    statusLabel: '已上课',
    pausedPending: false,
    isMakeup: false,
    billId: null,
    operable: false,
    ...overrides
  };
};

const lessonOf = (overrides: Partial<Lesson>): Lesson => {
  return {
    id: 1,
    studentId: 1,
    studentName: '张伟',
    subjectId: 1,
    subjectName: '数学',
    courseId: 1,
    lessonDate: '2026-12-05',
    slotId: 1,
    slotName: '第一段',
    slotStart: '09:00',
    slotEnd: '10:30',
    plannedMinutes: 90,
    actualMinutes: null,
    shortMinutes: 0,
    status: 'COMPLETED',
    statusLabel: '已上课',
    pausedPending: false,
    originType: 'NEW',
    originTypeLabel: '新建',
    isMakeup: false,
    originLessonId: null,
    originLessonDate: null,
    billId: null,
    billMonth: null,
    deductionState: null,
    deductionStateLabel: null,
    deductionAmount: 0,
    remark: '',
    hasNote: false,
    deferredFromDate: null,
    createdAt: '2026-12-01 10:00:00',
    updatedAt: '2026-12-01 10:00:00',
    ...overrides
  };
};

const attendanceOf = (overrides: {
  lesson?: Partial<Lesson>;
  reason?: Partial<AttendanceLesson['reason']>;
  makeup?: AttendanceLesson['makeup'];
}): AttendanceLesson => {
  return {
    lesson: lessonOf(overrides.lesson ?? {}),
    reason: {
      state: 'NONE',
      type: null,
      typeLabel: null,
      detail: null,
      attachments: [],
      ...overrides.reason
    },
    relatedDeferredLessonId: null,
    originalDate: null,
    makeup: overrides.makeup ?? null,
    actorName: '王老师',
    operatedAt: '2026-12-05 10:00:00',
    action: 'COMPLETE',
    actionLabel: '完成'
  };
};

const billOf = (overrides: Partial<Bill>): Bill => {
  return {
    id: 1,
    month: '2026-12',
    studentId: 1,
    studentName: '张伟',
    totalAmount: 100000,
    status: 'PAID',
    statusLabel: '已收',
    paidDate: '2026-12-20',
    remark: '',
    items: [],
    deductionTotal: 0,
    deductions: [],
    createdAt: '2026-12-01 10:00:00',
    updatedAt: '2026-12-01 10:00:00',
    ...overrides
  };
};

describe('月份增减', () => {
  test('同年内加减', () => {
    expect(addMonths('2026-05', 1)).toBe('2026-06');
    expect(addMonths('2026-05', -1)).toBe('2026-04');
  });

  test('跨年边界', () => {
    expect(addMonths('2026-12', 1)).toBe('2027-01');
    expect(addMonths('2027-01', -1)).toBe('2026-12');
    expect(addMonths('2026-12', 2)).toBe('2027-02');
    expect(addMonths('2027-03', -4)).toBe('2026-11');
  });

  test('非法入参原样返回', () => {
    expect(addMonths('bad', 1)).toBe('bad');
  });
});

describe('currentMonth / 展示格式化', () => {
  test('currentMonth 取日期的年月', () => {
    expect(currentMonth(new Date(2026, 11, 31))).toBe('2026-12');
    expect(currentMonth(new Date(2027, 0, 1))).toBe('2027-01');
  });

  test('monthLabel：2026-12 → 2026年12月', () => {
    expect(monthLabel('2026-12')).toBe('2026年12月');
  });

  test('shortDate / weekdayOf', () => {
    expect(shortDate('2026-12-05')).toBe('12月5日');
    // 2026-12-05 是周六
    expect(weekdayOf('2026-12-05')).toBe('周六');
    expect(weekdayOf('bad')).toBe('');
  });
});

describe('formatYuan：分 → 元展示', () => {
  test('整元去掉小数', () => {
    expect(formatYuan(12300)).toBe('123');
    expect(formatYuan(0)).toBe('0');
  });

  test('一位与两位小数', () => {
    expect(formatYuan(12350)).toBe('123.5');
    expect(formatYuan(12345)).toBe('123.45');
  });

  test('四舍五入到分', () => {
    expect(formatYuan(12345.6)).toBe('123.46');
  });
});

describe('groupLessonsByDate：排课视图按日期分组', () => {
  test('按插入顺序分组并计数（服务端已按日期时段排序）', () => {
    const groups = groupLessonsByDate([
      workbenchOf({ lessonId: 1, lessonDate: '2026-12-05' }),
      workbenchOf({ lessonId: 2, lessonDate: '2026-12-05' }),
      workbenchOf({ lessonId: 3, lessonDate: '2026-12-06', studentName: '李娜' })
    ]);
    expect(groups.length).toBe(2);
    expect(groups[0].date).toBe('2026-12-05');
    expect(groups[0].dateLabel).toBe('12月5日');
    expect(groups[0].count).toBe(2);
    expect(groups[0].lessons.map((l) => l.lessonId)).toEqual([1, 2]);
    expect(groups[1].count).toBe(1);
  });

  test('空列表返回空分组', () => {
    expect(groupLessonsByDate([])).toEqual([]);
  });
});

describe('lessonTagClass / attendanceMinutesText / reasonTextOf', () => {
  test('状态 → 样式类', () => {
    expect(lessonTagClass('COMPLETED')).toBe('tag-success');
    expect(lessonTagClass('PARTIAL')).toBe('tag-warning');
    expect(lessonTagClass('PENDING')).toBe('tag-primary');
    expect(lessonTagClass('LEAVE')).toBe('tag-plain');
    expect(lessonTagClass('CANCELLED')).toBe('tag-plain');
  });

  test('待上与请假展示 —，其余展示实上 / 计划', () => {
    expect(attendanceMinutesText(attendanceOf({ lesson: { status: 'PENDING' } }))).toBe('—');
    expect(attendanceMinutesText(attendanceOf({ lesson: { status: 'LEAVE' } }))).toBe('—');
    expect(
      attendanceMinutesText(attendanceOf({ lesson: { status: 'PARTIAL', actualMinutes: 60, plannedMinutes: 90 } }))
    ).toBe('60 / 90 分钟');
    expect(
      attendanceMinutesText(attendanceOf({ lesson: { status: 'COMPLETED', actualMinutes: null } }))
    ).toBe('0 / 90 分钟');
  });

  test('原因文本：NONE 不展示，MISSING 提示，STRUCTURED 拼类目与说明', () => {
    expect(reasonTextOf(attendanceOf({}))).toBe('');
    expect(reasonTextOf(attendanceOf({ reason: { state: 'MISSING' } }))).toBe('原因未填');
    expect(
      reasonTextOf(attendanceOf({ reason: { state: 'STRUCTURED', typeLabel: '生病', detail: '发烧' } }))
    ).toBe('生病：发烧');
    expect(reasonTextOf(attendanceOf({ reason: { state: 'LEGACY', typeLabel: null, detail: '手填备注' } }))).toBe(
      '手填备注'
    );
  });
});

describe('实际上课视图：按学生聚合与状态计数', () => {
  const lessons: AttendanceLesson[] = [
    attendanceOf({ lesson: { id: 1, studentId: 1, studentName: '张伟', status: 'COMPLETED', actualMinutes: 90 } }),
    attendanceOf({ lesson: { id: 2, studentId: 1, studentName: '张伟', status: 'PARTIAL', actualMinutes: 60 } }),
    attendanceOf({ lesson: { id: 3, studentId: 1, studentName: '张伟', status: 'LEAVE' } }),
    attendanceOf({ lesson: { id: 4, studentId: 2, studentName: '李娜', status: 'PENDING' } })
  ];

  test('groupAttendanceByStudent 聚合到课 / 请假 / 实上分钟', () => {
    const students = groupAttendanceByStudent(lessons);
    expect(students.length).toBe(2);
    expect(students[0].studentId).toBe(1);
    expect(students[0].attendedCount).toBe(2);
    expect(students[0].leaveCount).toBe(1);
    expect(students[0].actualMinutes).toBe(150);
    expect(students[1].attendedCount).toBe(0);
  });

  test('countLessonStatus 与契约口径一致（普通 PENDING 单列待上）', () => {
    const counts = countLessonStatus(lessons);
    expect(counts).toEqual({ completed: 1, partial: 1, leave: 1, pending: 1 });
  });

  test('sumDeductionAmount 只计活课次折价（分）', () => {
    const withDeduction: AttendanceLesson[] = [
      attendanceOf({ lesson: { id: 1, status: 'PARTIAL', deductionAmount: 3000 } }),
      attendanceOf({ lesson: { id: 2, status: 'COMPLETED', deductionAmount: 1000 } }),
      attendanceOf({ lesson: { id: 3, status: 'CANCELLED', deductionAmount: 9999 } }),
      attendanceOf({ lesson: { id: 4, status: 'PENDING', deductionAmount: 500 } })
    ];
    expect(sumDeductionAmount(withDeduction)).toBe(4500);
  });
});

describe('收费页：已收合计与状态筛选', () => {
  const bills: Bill[] = [
    billOf({ id: 1, status: 'PAID', totalAmount: 50000 }),
    billOf({ id: 2, status: 'UNPAID', totalAmount: 30000 }),
    billOf({ id: 3, status: 'PAID', totalAmount: 20000 }),
    billOf({ id: 4, status: 'CANCELLED', totalAmount: 10000 })
  ];

  test('sumPaidAmount 只计已收（分）', () => {
    expect(sumPaidAmount(bills)).toBe(70000);
  });

  test('countBillsByStatus 已收 / 未收计数（CANCELLED 不计）', () => {
    expect(countBillsByStatus(bills)).toEqual({ paidCount: 2, unpaidCount: 1 });
  });

  test('filterBillsByStatus', () => {
    expect(filterBillsByStatus(bills, 'ALL').length).toBe(4);
    expect(filterBillsByStatus(bills, 'PAID').map((b) => b.id)).toEqual([1, 3]);
    expect(filterBillsByStatus(bills, 'UNPAID').map((b) => b.id)).toEqual([2]);
  });

  test('billTagClass', () => {
    expect(billTagClass('PAID')).toBe('tag-success');
    expect(billTagClass('UNPAID')).toBe('tag-primary');
    expect(billTagClass('CANCELLED')).toBe('tag-plain');
  });
});
