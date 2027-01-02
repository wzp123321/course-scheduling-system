/* eslint-disable @typescript-eslint/no-explicit-any -- 测试夹具说明：Page/Component 配置与页面实例为运行时对象，mock 需动态结构 */
/**
 * 「今日」页交互单测（页面级）：覆盖 onShow 加载、失败态、一键完成、部分上课校验、
 * 请假校验与提交、防重入与失败提示。
 */
jest.mock('../api/workbench', () => ({ fetchOverview: jest.fn() }));
jest.mock('../api/lessons', () => ({
  completeLesson: jest.fn(),
  fetchLessonDetail: jest.fn(),
  leaveLesson: jest.fn(),
  partialLesson: jest.fn(),
  saveLessonNote: jest.fn(),
  updateLessonNote: jest.fn(),
  uploadImage: jest.fn()
}));
jest.mock('../api/auth', () => ({ ackGuide: jest.fn(() => Promise.resolve({})) }));
jest.mock('../api/meta', () => ({
  buildLessonStatusLabelMap: jest.fn(() => ({})),
  fetchEnums: jest.fn(),
  fetchLeaveReasons: jest.fn()
}));
jest.mock('../utils/auth', () => ({ getTeacher: jest.fn(() => null) }));

import { fetchOverview } from '../api/workbench';
import { completeLesson, leaveLesson, partialLesson } from '../api/lessons';
import { fetchEnums, fetchLeaveReasons } from '../api/meta';
import { Lesson, LessonAction, LessonDetail } from '../types/index';

const overviewMock = fetchOverview as jest.Mock;
const completeMock = completeLesson as jest.Mock;
const partialMock = partialLesson as jest.Mock;
const leaveMock = leaveLesson as jest.Mock;
const enumsMock = fetchEnums as jest.Mock;
const leaveReasonsMock = fetchLeaveReasons as jest.Mock;

interface PageInstance {
  data: Record<string, any>;
  setData: (patch: Record<string, unknown>) => void;
  [key: string]: any;
}

const wxMock = {
  showToast: jest.fn(),
  showLoading: jest.fn(),
  hideLoading: jest.fn(),
  stopPullDownRefresh: jest.fn(),
  chooseMedia: jest.fn(),
  getStorageSync: jest.fn(() => ''),
  setStorageSync: jest.fn(),
  removeStorageSync: jest.fn(),
  reLaunch: jest.fn()
};

let pageConfig: Record<string, any>;
(globalThis as unknown as { wx: unknown; Page: unknown }).wx = wxMock;

const flushAsync = (): Promise<void> => {
  return new Promise((resolve) => setTimeout(resolve, 0));
};

const wbLesson = (overrides: Partial<Record<string, unknown>> = {}) => {
  return {
    lessonId: 11,
    studentId: 3,
    studentName: '小明',
    subjectId: 1,
    subjectName: '语文',
    lessonDate: '2026-12-31',
    slotName: '16:00-18:00',
    slotStart: '16:00',
    slotEnd: '18:00',
    plannedMinutes: 120,
    actualMinutes: null,
    shortMinutes: 0,
    status: 'PENDING',
    statusLabel: '待上课',
    pausedPending: false,
    isMakeup: false,
    billId: null,
    operable: true,
    ...overrides
  };
};

const lessonBase = (overrides: Partial<Lesson> = {}): Lesson => {
  return {
    id: 11,
    studentId: 3,
    studentName: '小明',
    subjectId: 1,
    subjectName: '语文',
    courseId: 5,
    lessonDate: '2026-12-31',
    slotId: 1,
    slotName: '16:00-18:00',
    slotStart: '16:00',
    slotEnd: '18:00',
    plannedMinutes: 120,
    actualMinutes: 120,
    shortMinutes: 0,
    status: 'COMPLETED',
    statusLabel: '已完成',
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
    hasNote: false,
    deferredFromDate: null,
    createdAt: '',
    updatedAt: '',
    ...overrides
  };
};

const detailOf = (overrides: Partial<Lesson> = {}): LessonDetail => {
  return { ...lessonBase(overrides), note: null, operationLogs: [] };
};

const actionOf = (overrides: Partial<Lesson> = {}): LessonAction => {
  return { lesson: detailOf(overrides), deferredLessonId: null, cancelledDeferredLessonId: null };
};

const overviewOf = (lessons: unknown[]) => {
  return {
    date: '2026-12-31',
    month: '2026-12',
    stats: { todayLessonCount: lessons.length, monthPendingCount: 2, todoCount: 0, missedCount: 0 },
    todayLessons: lessons,
    todos: []
  };
};

const createPage = (): PageInstance => {
  const inst = {
    ...pageConfig,
    data: JSON.parse(JSON.stringify(pageConfig.data))
  } as PageInstance;
  inst.setData = (patch: Record<string, unknown>) => {
    Object.assign(inst.data, patch);
  };
  return inst;
};

const openedPage = (): PageInstance => {
  const page = createPage();
  page.onShow();
  return page;
};

beforeAll(() => {
  (globalThis as unknown as { Page: (cfg: Record<string, unknown>) => void }).Page = (cfg) => {
    pageConfig = cfg;
  };
  require('../pages/today/index');
});

beforeEach(() => {
  jest.clearAllMocks();
  enumsMock.mockResolvedValue({ lessonStatus: [] });
  overviewMock.mockResolvedValue(overviewOf([wbLesson()]));
  leaveReasonsMock.mockResolvedValue([{ code: 'SICK', label: '病假' }]);
});

describe('pages/today 加载', () => {
  test('onShow 拉取概览并渲染今日课次与待点统计', async () => {
    const page = openedPage();
    await flushAsync();
    expect(overviewMock).toHaveBeenCalled();
    expect(page.data.loading).toBe(false);
    expect(page.data.loadFailed).toBe(false);
    expect(page.data.lessons).toHaveLength(1);
    expect(page.data.lessons[0]).toMatchObject({ lessonId: 11, studentName: '小明', status: 'PENDING' });
    expect(page.data.pendingToday).toBe(1);
    expect(page.data.displayDate).toBeTruthy();
  });

  test('概览失败置失败态并清空列表，可重试', async () => {
    overviewMock.mockRejectedValueOnce(new Error('network'));
    const page = openedPage();
    await flushAsync();
    expect(page.data.loadFailed).toBe(true);
    expect(page.data.loading).toBe(false);
    expect(page.data.lessons).toEqual([]);
    expect(page.data.pendingToday).toBe(0);

    overviewMock.mockResolvedValue(overviewOf([wbLesson()]));
    page.onRetryTap();
    await flushAsync();
    expect(page.data.loadFailed).toBe(false);
    expect(page.data.lessons).toHaveLength(1);
  });
});

describe('pages/today 一键完成', () => {
  test('打开面板后提交：调用 completeLesson 并本地更新课次与待点数量', async () => {
    completeMock.mockResolvedValue(actionOf({ actualMinutes: 120 }));
    const page = openedPage();
    await flushAsync();

    page.onOpenComplete({ currentTarget: { dataset: { id: 11 } } });
    expect(page.data.sheetVisible).toBe(true);
    expect(page.data.sheetType).toBe('complete');

    page.onSubmitComplete();
    await flushAsync();
    expect(completeMock).toHaveBeenCalledWith(11, {});
    expect(page.data.sheetVisible).toBe(false);
    expect(page.data.lessons[0].status).toBe('COMPLETED');
    expect(page.data.pendingToday).toBe(0);
    expect(page.data.stats.monthPendingCount).toBe(1);
    expect(wxMock.showToast).toHaveBeenCalledWith({ title: '已完成 · 可补录课后记录', icon: 'none' });
  });

  test('submitting 期间防重入：重复点击不重复提交', async () => {
    completeMock.mockResolvedValue(actionOf());
    const page = openedPage();
    await flushAsync();
    page.onOpenComplete({ currentTarget: { dataset: { id: 11 } } });

    page.data.submitting = true;
    page.onSubmitComplete();
    await flushAsync();
    expect(completeMock).not.toHaveBeenCalled();
  });

  test('提交失败提示错误并复位 submitting', async () => {
    completeMock.mockRejectedValue(new Error('状态已变更'));
    const page = openedPage();
    await flushAsync();
    page.onOpenComplete({ currentTarget: { dataset: { id: 11 } } });
    page.onSubmitComplete();
    await flushAsync();

    expect(wxMock.showToast).toHaveBeenCalledWith(
      expect.objectContaining({ title: '状态已变更', icon: 'none' })
    );
    expect(page.data.submitting).toBe(false);
  });
});

describe('pages/today 部分上课', () => {
  test('实上时长越界时拦截并提示，不调用接口', async () => {
    const page = openedPage();
    await flushAsync();
    page.onOpenPartial({ currentTarget: { dataset: { id: 11 } } });
    expect(page.data.sheetType).toBe('partial');

    page.onMinutesInput({ detail: { value: '9999' } });
    expect(page.data.partialValid).toBe(false);
    expect(page.data.partialPreview).toContain('实上时长需为 1 至 119 分钟的整数');

    page.onSubmitPartial();
    await flushAsync();
    expect(partialMock).not.toHaveBeenCalled();
    expect(wxMock.showToast).toHaveBeenCalledWith({
      title: '实上时长需少于计划 120 分钟，如已上满请使用一键完成',
      icon: 'none'
    });
  });

  test('有单价快照时实时预览折价金额，无单价退回服务端计算提示', async () => {
    overviewMock.mockResolvedValue(overviewOf([wbLesson({ unitPrice: 20000 })]));
    const page = openedPage();
    await flushAsync();
    page.onOpenPartial({ currentTarget: { dataset: { id: 11 } } });
    page.onMinutesInput({ detail: { value: '90' } });
    // 少上 30/120 × 单价 20000 分 = 5000 分 → ¥50
    expect(page.data.partialPreview).toContain('少上 30 分钟 · 折价约 ¥50');

    overviewMock.mockResolvedValue(overviewOf([wbLesson()]));
    const page2 = openedPage();
    await flushAsync();
    page2.onOpenPartial({ currentTarget: { dataset: { id: 11 } } });
    page2.onMinutesInput({ detail: { value: '90' } });
    expect(page2.data.partialPreview).toContain('折价由服务端按单价快照计算');
  });

  test('合法时长实时预览少上时长，提交调用 partialLesson', async () => {
    partialMock.mockResolvedValue(actionOf({ status: 'PARTIAL', statusLabel: '部分上课', actualMinutes: 90, shortMinutes: 30 }));
    const page = openedPage();
    await flushAsync();
    page.onOpenPartial({ currentTarget: { dataset: { id: 11 } } });

    page.onMinutesInput({ detail: { value: '90' } });
    expect(page.data.partialValid).toBe(true);
    expect(page.data.partialPreview).toContain('少上 30 分钟');

    page.onSubmitPartial();
    await flushAsync();
    expect(partialMock).toHaveBeenCalledWith(11, { actualMinutes: 90 });
    expect(page.data.sheetVisible).toBe(false);
    expect(page.data.submitting).toBe(false);
  });
});

describe('pages/today 请假', () => {
  test('打开面板拉取原因类目；未选类目提交被拦截', async () => {
    const page = openedPage();
    await flushAsync();
    await page.onOpenLeave({ currentTarget: { dataset: { id: 11 } } });
    expect(leaveReasonsMock).toHaveBeenCalled();
    expect(page.data.leaveReasons).toEqual([{ code: 'SICK', label: '病假' }]);

    page.onSubmitLeave();
    await flushAsync();
    expect(leaveMock).not.toHaveBeenCalled();
    expect(wxMock.showToast).toHaveBeenCalledWith({ title: '请选择原因类目', icon: 'none' });

    page.onReasonTap({ currentTarget: { dataset: { code: 'SICK' } } });
    page.onSubmitLeave();
    await flushAsync();
    expect(wxMock.showToast).toHaveBeenCalledWith({ title: '请填写原因说明', icon: 'none' });
    expect(leaveMock).not.toHaveBeenCalled();
  });

  test('填写类目与说明后提交调用 leaveLesson', async () => {
    leaveMock.mockResolvedValue(actionOf({ status: 'LEAVE', statusLabel: '请假', actualMinutes: null }));
    const page = openedPage();
    await flushAsync();
    await page.onOpenLeave({ currentTarget: { dataset: { id: 11 } } });
    page.onReasonTap({ currentTarget: { dataset: { code: 'SICK' } } });
    page.onDetailInput({ detail: { value: ' 发烧请假 ' } });
    page.onSubmitLeave();
    await flushAsync();
    expect(leaveMock).toHaveBeenCalledWith(11, { reasonType: 'SICK', reasonDetail: '发烧请假' });
    expect(wxMock.showToast).toHaveBeenCalledWith({ title: '已请假 · 已生成 1 节待排', icon: 'none' });
    expect(page.data.sheetVisible).toBe(false);
    expect(page.data.submitting).toBe(false);
  });
});
