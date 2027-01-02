/* eslint-disable @typescript-eslint/no-explicit-any -- 测试夹具说明：Page/Component 配置与页面实例为运行时对象，mock 需动态结构 */
/**
 * 「月度」页交互单测（页面级）：覆盖首次加载与去重、排课分页合并、失败清态与重试、
 * 学科筛选重查、月份切换、双视图切换与实际上课投影、学生展开拉取课后记录（缓存 + 去重）、
 * 过期响应丢弃。
 */
jest.mock('../api/workbench', () => ({
  fetchMonthLessons: jest.fn(),
  fetchAttendance: jest.fn()
}));
jest.mock('../api/lessons', () => ({ fetchLessonNotes: jest.fn() }));
jest.mock('../api/meta', () => ({ fetchSubjects: jest.fn() }));

import { fetchAttendance, fetchMonthLessons } from '../api/workbench';
import { fetchLessonNotes } from '../api/lessons';
import { fetchSubjects } from '../api/meta';
import { statusBarSegments } from '../pages/month/helpers';
import {
  AttendanceLesson,
  AttendanceResult,
  Lesson,
  Subject,
  WorkbenchLesson
} from '../types/index';

const monthLessonsMock = fetchMonthLessons as jest.Mock;
const attendanceMock = fetchAttendance as jest.Mock;
const notesMock = fetchLessonNotes as jest.Mock;
const subjectsMock = fetchSubjects as jest.Mock;

interface PageInstance {
  data: Record<string, any>;
  setData: (patch: Record<string, unknown>) => void;
  [key: string]: any;
}

let pageConfig: Record<string, any>;
(globalThis as unknown as { wx: unknown }).wx = {};

const flushAsync = (): Promise<void> => {
  return new Promise((resolve) => setTimeout(resolve, 0));
};

const flushAll = async (): Promise<void> => {
  await flushAsync();
  await flushAsync();
  await flushAsync();
};

const wbLesson = (overrides: Partial<WorkbenchLesson> = {}): WorkbenchLesson => {
  return {
    lessonId: 1,
    studentId: 1,
    studentName: '张伟',
    subjectId: 1,
    subjectName: '语文',
    lessonDate: '2026-12-05',
    slotName: '第一段',
    slotStart: '09:00',
    slotEnd: '10:30',
    plannedMinutes: 90,
    actualMinutes: 90,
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

const lessonOf = (overrides: Partial<Lesson> = {}): Lesson => {
  return {
    id: 11,
    studentId: 1,
    studentName: '张伟',
    subjectId: 1,
    subjectName: '语文',
    courseId: 5,
    lessonDate: '2026-12-05',
    slotId: 1,
    slotName: '第一段',
    slotStart: '09:00',
    slotEnd: '10:30',
    plannedMinutes: 90,
    actualMinutes: 90,
    shortMinutes: 0,
    status: 'COMPLETED',
    statusLabel: '已上课',
    pausedPending: false,
    originType: 'NORMAL',
    originTypeLabel: '正常',
    isMakeup: false,
    originLessonId: null,
    originLessonDate: null,
    billId: null,
    billMonth: null,
    deductionState: null,
    deductionStateLabel: null,
    deductionAmount: 0,
    remark: '',
    hasNote: true,
    deferredFromDate: null,
    createdAt: '',
    updatedAt: '',
    ...overrides
  };
};

const attendanceLesson = (overrides: Partial<Lesson> = {}): AttendanceLesson => {
  return {
    lesson: lessonOf(overrides),
    reason: { state: 'NONE', type: null, typeLabel: null, detail: null, attachments: [] },
    relatedDeferredLessonId: null,
    originalDate: null,
    makeup: null,
    actorName: '张老师',
    operatedAt: '2026-12-05 10:31:00',
    action: 'COMPLETE',
    actionLabel: '一键完成'
  };
};

const attendanceOf = (lessons: AttendanceLesson[]): AttendanceResult => {
  return {
    month: '2026-12',
    today: '2026-12-31',
    slots: [],
    lessons,
    summary: {
      completedCount: 1,
      partialCount: 0,
      leaveCount: 0,
      pausedPendingCount: 0,
      waitingCount: 0,
      attendedCount: 1,
      notAttendedCount: 0,
      actualMinutes: 90,
      shortMinutes: 0,
      makeupAttendedCount: 0
    },
    deferrals: {
      items: [],
      currentPendingCount: 0,
      currentScheduledCount: 0,
      historyPendingCount: 0,
      historyPendingMonths: []
    }
  };
};

const subjectOf = (id: number, name: string): Subject => {
  return { id, name, enabled: true, sortOrder: id, studentCount: 1, priceMin: null, priceMax: null };
};

const createPage = (): PageInstance => {
  const inst = {
    ...pageConfig,
    data: JSON.parse(JSON.stringify(pageConfig.data))
  } as PageInstance;
  // 非渲染态里可变对象逐页隔离，避免用例间串数据
  inst.noteCache = {};
  inst.noteInflight = {};
  inst.subjects = [];
  inst.scheduleLoadedKey = '';
  inst.attendanceLoadedMonth = '';
  inst.inited = false;
  inst.setData = (patch: Record<string, unknown>) => {
    Object.assign(inst.data, patch);
  };
  return inst;
};

/** onLoad → 固定月份为 2026-12（屏蔽真实当前月）→ 返回页面实例（未触发 onShow） */
const pageAtDecember = (): PageInstance => {
  const page = createPage();
  page.onLoad();
  page.setData({ month: '2026-12', monthLabel: '2026年12月' });
  return page;
};

beforeAll(() => {
  (globalThis as unknown as { Page: (cfg: Record<string, unknown>) => void }).Page = (cfg) => {
    pageConfig = cfg;
  };
  require('../pages/month/index');
});

beforeEach(() => {
  jest.clearAllMocks();
  subjectsMock.mockResolvedValue([subjectOf(1, '语文')]);
  monthLessonsMock.mockResolvedValue({ lessons: [wbLesson()], total: 1 });
  attendanceMock.mockResolvedValue(attendanceOf([attendanceLesson()]));
  notesMock.mockResolvedValue([
    {
      lessonId: 11,
      content: '课堂表现很好',
      homework: '',
      feedback: '',
      createdAt: '2026-12-05 10:00:00',
      updatedAt: '2026-12-05 10:00:00'
    }
  ]);
});

describe('pages/month 排课视图', () => {
  test('onShow 首次加载：拉学科与排课，二次 onShow 不重复请求', async () => {
    const page = pageAtDecember();
    page.onShow();
    await flushAll();

    expect(subjectsMock).toHaveBeenCalledWith(true);
    expect(page.data.subjectNames).toEqual(['全部学科', '语文']);
    expect(monthLessonsMock).toHaveBeenCalledWith('2026-12', undefined, 1, 100);
    expect(page.data.scheduleLoading).toBe(false);
    expect(page.data.scheduleError).toBe(false);
    expect(page.data.scheduleTotal).toBe(1);
    expect(page.data.scheduleGroups).toHaveLength(1);
    expect(page.data.scheduleGroups[0].lessons[0]).toMatchObject({
      id: 1,
      time: '09:00-10:30',
      studentName: '张伟',
      statusLabel: '已上课'
    });

    page.onShow();
    await flushAll();
    expect(monthLessonsMock).toHaveBeenCalledTimes(1);
  });

  test('整月超过 100 条时分页合并（size 固定 100）', async () => {
    const first = Array.from({ length: 100 }, (_, i) =>
      wbLesson({ lessonId: i + 1, lessonDate: '2026-12-05' })
    );
    const second = Array.from({ length: 50 }, (_, i) =>
      wbLesson({ lessonId: 101 + i, lessonDate: '2026-12-05' })
    );
    monthLessonsMock.mockResolvedValueOnce({ lessons: first, total: 150 });
    monthLessonsMock.mockResolvedValueOnce({ lessons: second, total: 150 });

    const page = pageAtDecember();
    page.onShow();
    await flushAll();

    expect(monthLessonsMock).toHaveBeenNthCalledWith(1, '2026-12', undefined, 1, 100);
    expect(monthLessonsMock).toHaveBeenNthCalledWith(2, '2026-12', undefined, 2, 100);
    expect(page.data.scheduleTotal).toBe(150);
    expect(page.data.scheduleGroups).toHaveLength(1);
    expect(page.data.scheduleGroups[0].count).toBe(150);
    expect(page.data.scheduleLoading).toBe(false);
  });

  test('拉取失败清空列表并置错误态，重试可恢复', async () => {
    const page = pageAtDecember();
    monthLessonsMock.mockRejectedValueOnce(new Error('网络错误'));
    page.loadSchedule();
    await flushAll();

    expect(page.data.scheduleGroups).toEqual([]);
    expect(page.data.scheduleTotal).toBe(0);
    expect(page.data.scheduleError).toBe(true);
    expect(page.data.scheduleLoading).toBe(false);

    monthLessonsMock.mockResolvedValueOnce({ lessons: [wbLesson()], total: 1 });
    page.loadSchedule();
    await flushAll();

    expect(page.data.scheduleError).toBe(false);
    expect(page.data.scheduleGroups).toHaveLength(1);
  });

  test('学科筛选变更按 subjectId 重查；同项不重复请求', async () => {
    const page = pageAtDecember();
    page.onShow();
    await flushAll();
    expect(monthLessonsMock).toHaveBeenCalledTimes(1);

    page.onSubjectChange({ detail: { value: '0' } });
    await flushAll();
    expect(monthLessonsMock).toHaveBeenCalledTimes(1);

    page.onSubjectChange({ detail: { value: '1' } });
    await flushAll();
    expect(page.data.subjectIndex).toBe(1);
    expect(monthLessonsMock).toHaveBeenLastCalledWith('2026-12', 1, 1, 100);
  });

  test('切月清空旧数据并按新月份重查', async () => {
    const page = pageAtDecember();
    page.onShow();
    await flushAll();

    monthLessonsMock.mockResolvedValue({ lessons: [], total: 0 });
    page.onPrevMonth();
    await flushAll();

    expect(page.data.month).toBe('2026-11');
    expect(page.data.monthLabel).toBe('2026年11月');
    expect(monthLessonsMock).toHaveBeenLastCalledWith('2026-11', undefined, 1, 100);
    expect(page.data.scheduleGroups).toEqual([]);
  });

  test('过期响应被丢弃：先发的请求后返回不覆盖新月份结果', async () => {
    let resolveStale: (value: { lessons: WorkbenchLesson[]; total: number }) => void = () => {};
    monthLessonsMock.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveStale = resolve;
        })
    );
    const page = pageAtDecember();
    page.loadSchedule();

    monthLessonsMock.mockResolvedValueOnce({
      lessons: [wbLesson({ lessonId: 99, studentName: '新月份学生' })],
      total: 1
    });
    page.onPrevMonth();
    await flushAll();
    expect(page.data.month).toBe('2026-11');
    expect(page.data.scheduleGroups[0].lessons[0].studentName).toBe('新月份学生');

    resolveStale({ lessons: [wbLesson({ lessonId: 1, studentName: '旧月份学生' })], total: 1 });
    await flushAll();
    expect(page.data.scheduleGroups[0].lessons[0].studentName).toBe('新月份学生');
  });
});

describe('pages/month 实际上课视图', () => {
  test('切到实际上课视图：拉取考勤并投影汇总与学生分组', async () => {
    const page = pageAtDecember();
    page.onShow();
    await flushAll();

    page.onSwitchView({ currentTarget: { dataset: { view: 'attendance' } } });
    await flushAll();

    expect(page.data.view).toBe('attendance');
    expect(attendanceMock).toHaveBeenCalledWith('2026-12');
    expect(page.data.attendanceLoading).toBe(false);
    expect(page.data.summary).toMatchObject({
      completedCount: 1,
      totalCount: 1,
      actualMinutes: 90
    });
    expect(page.data.students).toHaveLength(1);
    expect(page.data.students[0]).toMatchObject({
      studentId: 1,
      studentName: '张伟',
      expanded: false
    });
    expect(page.data.students[0].lessons[0]).toMatchObject({
      key: '11',
      minutesText: '90 / 90 分钟'
    });
  });

  test('同月内来回切视图不重复请求；切月后在实际上课视图直接按新月份重查', async () => {
    const page = pageAtDecember();
    page.onShow();
    await flushAll();

    page.onSwitchView({ currentTarget: { dataset: { view: 'attendance' } } });
    await flushAll();
    expect(attendanceMock).toHaveBeenCalledTimes(1);

    page.onSwitchView({ currentTarget: { dataset: { view: 'schedule' } } });
    await flushAll();
    page.onSwitchView({ currentTarget: { dataset: { view: 'attendance' } } });
    await flushAll();
    expect(attendanceMock).toHaveBeenCalledTimes(1);

    attendanceMock.mockResolvedValue(attendanceOf([]));
    page.onNextMonth();
    await flushAll();
    expect(page.data.month).toBe('2027-01');
    expect(attendanceMock).toHaveBeenLastCalledWith('2027-01');
  });

  test('实际上课失败清空汇总与明细并置错误态', async () => {
    const page = pageAtDecember();
    page.onShow();
    await flushAll();
    page.onSwitchView({ currentTarget: { dataset: { view: 'attendance' } } });
    await flushAll();

    attendanceMock.mockRejectedValueOnce(new Error('网络错误'));
    page.onNextMonth();
    await flushAll();

    expect(page.data.attendanceError).toBe(true);
    expect(page.data.attendanceLoading).toBe(false);
    expect(page.data.summary).toBeNull();
    expect(page.data.students).toEqual([]);
  });

  test('展开学生按需拉课后记录，缓存命中后再次展开不重复请求', async () => {
    const page = pageAtDecember();
    page.onShow();
    await flushAll();
    page.onSwitchView({ currentTarget: { dataset: { view: 'attendance' } } });
    await flushAll();

    page.onToggleStudent({ currentTarget: { dataset: { index: 0 } } });
    expect(page.data.students[0].expanded).toBe(true);
    expect(page.data.students[0].lessons[0].noteLoading).toBe(true);
    await flushAll();

    expect(notesMock).toHaveBeenCalledWith([11]);
    expect(page.data.students[0].lessons[0].noteText).toBe('课堂表现很好');
    expect(page.data.students[0].lessons[0].noteLoading).toBe(false);

    // 收起再展开：正文已缓存，不再请求
    page.onToggleStudent({ currentTarget: { dataset: { index: 0 } } });
    page.onToggleStudent({ currentTarget: { dataset: { index: 0 } } });
    await flushAll();
    expect(notesMock).toHaveBeenCalledTimes(1);
    expect(page.data.students[0].lessons[0].noteText).toBe('课堂表现很好');
  });

  test('越界索引的展开事件被忽略', async () => {
    const page = pageAtDecember();
    page.onShow();
    await flushAll();
    page.onSwitchView({ currentTarget: { dataset: { view: 'attendance' } } });
    await flushAll();

    page.onToggleStudent({ currentTarget: { dataset: { index: 5 } } });
    page.onToggleStudent({ currentTarget: { dataset: { index: -1 } } });
    expect(page.data.students[0].expanded).toBe(false);
    expect(notesMock).not.toHaveBeenCalled();
  });

  test('待加载课次超过 100 节时按 100 分片请求并合并结果', async () => {
    const page = pageAtDecember();
    notesMock.mockImplementation(async (ids: number[]) =>
      ids.map((id) => ({
        lessonId: id,
        content: `记录${id}`,
        homework: '',
        feedback: '',
        createdAt: '',
        updatedAt: ''
      }))
    );

    const ids = Array.from({ length: 150 }, (_, i) => i + 1);
    page.fetchNotes(ids);
    await flushAll();

    expect(notesMock).toHaveBeenCalledTimes(2);
    expect(notesMock.mock.calls[0][0]).toHaveLength(100);
    expect(notesMock.mock.calls[1][0]).toHaveLength(50);
    expect(page.noteCache[1]).toBe('记录1');
    expect(page.noteCache[150]).toBe('记录150');
    expect(Object.keys(page.noteInflight)).toHaveLength(0);
  });

  test('实际上课汇总产出状态占比条分段；空汇总与切月失败清空', async () => {
    expect(
      statusBarSegments({ completedCount: 2, partialCount: 1, leaveCount: 0, waitingCount: 1 })
    ).toEqual([
      { label: '到课', count: 2, tone: 'success' },
      { label: '部分', count: 1, tone: 'warning' },
      { label: '待点', count: 1, tone: 'plain' }
    ]);
    expect(statusBarSegments({ completedCount: 0, partialCount: 0, leaveCount: 0, waitingCount: 0 })).toEqual([]);

    const page = pageAtDecember();
    page.onShow();
    await flushAll();
    page.onSwitchView({ currentTarget: { dataset: { view: 'attendance' } } });
    await flushAll();
    expect(page.data.statusBars).toEqual([{ label: '到课', count: 1, tone: 'success' }]);

    attendanceMock.mockRejectedValueOnce(new Error('网络错误'));
    page.onNextMonth();
    await flushAll();
    expect(page.data.statusBars).toEqual([]);
  });
});
