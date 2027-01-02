/* eslint-disable @typescript-eslint/no-explicit-any -- 测试夹具说明：Page/Component 配置与页面实例为运行时对象，mock 需动态结构 */
/**
 * 「收费」页交互单测（页面级）：覆盖首次加载（汇总流 + 列表流）、汇总分页拉齐、
 * 列表行投影、已收/未收筛选重查、加载更多、失败清态、月份切换、
 * 详情半屏面板与竞态（仅展示最后一次点击）、关闭详情。
 */
jest.mock('../api/bills', () => ({
  fetchBills: jest.fn(),
  fetchBillDetail: jest.fn()
}));

import { fetchBillDetail, fetchBills } from '../api/bills';
import { Bill, BillDetail } from '../types/index';

const billsMock = fetchBills as jest.Mock;
const detailMock = fetchBillDetail as jest.Mock;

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

const billOf = (overrides: Partial<Bill> = {}): Bill => {
  return {
    id: 1,
    month: '2026-12',
    studentId: 3,
    studentName: '小明',
    totalAmount: 120000,
    status: 'PAID',
    statusLabel: '已收',
    paidDate: '2026-12-10',
    remark: '',
    items: [
      {
        id: 1,
        subjectId: 1,
        subjectName: '语文',
        itemType: 'NORMAL',
        itemTypeLabel: '本月课时',
        sourceMonth: '2026-12',
        lessonCount: 8,
        unitPrice: 15000,
        subtotal: 120000
      }
    ],
    deductionTotal: 0,
    deductions: [],
    createdAt: '2026-12-01 08:00:00',
    updatedAt: '2026-12-10 08:00:00',
    ...overrides
  };
};

const detailOf = (overrides: Partial<Bill> = {}): BillDetail => {
  return {
    ...billOf(overrides),
    operationLogs: []
  };
};

const createPage = (): PageInstance => {
  const inst = {
    ...pageConfig,
    data: JSON.parse(JSON.stringify(pageConfig.data))
  } as PageInstance;
  inst.detailRequestId = 0;
  inst.inited = false;
  inst.setData = (patch: Record<string, unknown>) => {
    Object.assign(inst.data, patch);
  };
  return inst;
};

/** onLoad → 固定月份 2026-12（屏蔽真实当前月） */
const pageAtDecember = (): PageInstance => {
  const page = createPage();
  page.onLoad();
  page.setData({ month: '2026-12', monthLabel: '2026年12月' });
  return page;
};

/** 按 size 分流：100=汇总流，20=列表流 */
const routeBills = (
  summary: { list: Bill[]; total: number },
  list: { list: Bill[]; total: number }
): void => {
  billsMock.mockImplementation((_month: string, _status: string | undefined, _page: number, size: number) =>
    Promise.resolve(size === 100 ? summary : list)
  );
};

beforeAll(() => {
  (globalThis as unknown as { Page: (cfg: Record<string, unknown>) => void }).Page = (cfg) => {
    pageConfig = cfg;
  };
  require('../pages/bills/index');
});

beforeEach(() => {
  jest.clearAllMocks();
  routeBills({ list: [billOf()], total: 1 }, { list: [billOf()], total: 1 });
  detailMock.mockResolvedValue(detailOf());
});

describe('pages/bills 列表与汇总', () => {
  test('onShow 并行拉汇总流（size=100）与列表流（size=20），渲染汇总与行数据', async () => {
    const page = pageAtDecember();
    page.onShow();
    await flushAll();

    expect(billsMock).toHaveBeenCalledWith('2026-12', undefined, 1, 100);
    expect(billsMock).toHaveBeenCalledWith('2026-12', undefined, 1, 20);
    expect(page.data.summary).toEqual({ paidYuan: '1200', paidCount: 1, unpaidCount: 0 });
    expect(page.data.listLoading).toBe(false);
    expect(page.data.listError).toBe(false);
    expect(page.data.bills).toHaveLength(1);
    expect(page.data.bills[0]).toMatchObject({
      id: 1,
      studentName: '小明',
      totalYuan: '1200',
      statusLabel: '已收',
      itemSummary: '8 节 × ¥150',
      deductionYuan: ''
    });

    page.onShow();
    await flushAll();
    expect(billsMock).toHaveBeenCalledTimes(2);
  });

  test('汇总流超过 100 条时分页拉齐整月已收口径', async () => {
    const first = Array.from({ length: 100 }, (_, i) =>
      billOf({ id: i + 1, totalAmount: 10000, status: 'PAID' })
    );
    const second = [billOf({ id: 101, totalAmount: 5000, status: 'UNPAID', statusLabel: '未收' })];
    billsMock.mockImplementation((_m: string, _s: string | undefined, page: number, size: number) => {
      if (size === 100) {
        return Promise.resolve(page === 1 ? { list: first, total: 101 } : { list: second, total: 101 });
      }
      return Promise.resolve({ list: [billOf()], total: 1 });
    });

    const page = pageAtDecember();
    page.onShow();
    await flushAll();

    expect(billsMock).toHaveBeenCalledWith('2026-12', undefined, 2, 100);
    expect(page.data.summary).toEqual({ paidYuan: '10000', paidCount: 100, unpaidCount: 1 });
  });

  test('已收/未收筛选按服务端 status 重查，列表重置第 1 页；同项不重复请求', async () => {
    const page = pageAtDecember();
    page.onShow();
    await flushAll();
    billsMock.mockClear();

    page.onFilterChange({ currentTarget: { dataset: { filter: 'PAID' } } });
    await flushAll();
    expect(page.data.filter).toBe('PAID');
    expect(billsMock).toHaveBeenCalledWith('2026-12', 'PAID', 1, 20);
    expect(billsMock).toHaveBeenCalledTimes(1);

    page.onFilterChange({ currentTarget: { dataset: { filter: 'PAID' } } });
    page.onFilterChange({ currentTarget: { dataset: { filter: 'BAD' } } });
    await flushAll();
    expect(billsMock).toHaveBeenCalledTimes(1);
  });

  test('加载更多：有下一页时追加，无下一页或加载中不重复请求', async () => {
    const page1 = [billOf({ id: 1 }), billOf({ id: 2 })];
    const page2 = [billOf({ id: 3 })];
    billsMock.mockImplementation((_m: string, _s: string | undefined, page: number, size: number) => {
      if (size === 100) {
        return Promise.resolve({ list: [billOf()], total: 1 });
      }
      return Promise.resolve(page === 1 ? { list: page1, total: 3 } : { list: page2, total: 3 });
    });

    const page = pageAtDecember();
    page.onShow();
    await flushAll();
    expect(page.data.listHasMore).toBe(true);
    expect(page.data.bills).toHaveLength(2);

    page.onLoadMore();
    await flushAll();
    expect(billsMock).toHaveBeenCalledWith('2026-12', undefined, 2, 20);
    expect(page.data.bills).toHaveLength(3);
    expect(page.data.listHasMore).toBe(false);

    billsMock.mockClear();
    page.onLoadMore();
    await flushAll();
    expect(billsMock).not.toHaveBeenCalled();
  });

  test('列表失败清空列表与总数并置错误态；汇总失败归零', async () => {
    billsMock.mockRejectedValue(new Error('网络错误'));
    const page = pageAtDecember();
    page.onShow();
    await flushAll();

    expect(page.data.bills).toEqual([]);
    expect(page.data.listError).toBe(true);
    expect(page.data.listLoading).toBe(false);
    expect(page.data.listHasMore).toBe(false);
    expect(page.data.summary).toEqual({ paidYuan: '0', paidCount: 0, unpaidCount: 0 });
  });

  test('切月重置展示并重查两条查询流', async () => {
    const page = pageAtDecember();
    page.onShow();
    await flushAll();
    billsMock.mockClear();

    routeBills({ list: [], total: 0 }, { list: [], total: 0 });
    page.onNextMonth();
    await flushAll();

    expect(page.data.month).toBe('2027-01');
    expect(page.data.monthLabel).toBe('2027年1月');
    expect(page.data.detail).toBeNull();
    expect(billsMock).toHaveBeenCalledWith('2027-01', undefined, 1, 100);
    expect(billsMock).toHaveBeenCalledWith('2027-01', undefined, 1, 20);
  });

  test('切走再切回同一月份：更早的在途响应不覆盖最新响应', async () => {
    const listPending: Array<{
      month: string;
      resolve: (v: { list: Bill[]; total: number }) => void;
    }> = [];
    billsMock.mockImplementation((month: string, _s: string | undefined, _page: number, size: number) => {
      if (size === 100) {
        return Promise.resolve({ list: [], total: 0 });
      }
      if (month === '2026-12') {
        return new Promise((resolve) => {
          listPending.push({ month, resolve });
        });
      }
      return Promise.resolve({ list: [billOf({ id: 8, studentName: '十一月学生' })], total: 1 });
    });

    const page = pageAtDecember();
    page.onShow();
    await flushAsync();
    expect(listPending).toHaveLength(1);

    page.onPrevMonth();
    await flushAll();
    expect(page.data.month).toBe('2026-11');
    expect(page.data.bills[0].studentName).toBe('十一月学生');

    page.onNextMonth();
    await flushAsync();
    expect(page.data.month).toBe('2026-12');
    expect(listPending).toHaveLength(2);

    // 最新一次 12 月请求先回
    listPending[1].resolve({ list: [billOf({ id: 9, studentName: '最新十二月' })], total: 1 });
    await flushAll();
    expect(page.data.bills[0].studentName).toBe('最新十二月');

    // 最早那次 12 月请求后回：必须被丢弃
    listPending[0].resolve({ list: [billOf({ id: 1, studentName: '旧十二月' })], total: 1 });
    await flushAll();
    expect(page.data.bills[0].studentName).toBe('最新十二月');
  });

  test('过期响应被丢弃：切月后旧月份响应不覆盖新月份列表', async () => {
    let stalePending: ((v: { list: Bill[]; total: number }) => void) | null = null;
    billsMock.mockImplementation((_m: string, _s: string | undefined, _page: number, size: number) => {
      if (size === 100) {
        return Promise.resolve({ list: [], total: 0 });
      }
      if (stalePending === null) {
        return new Promise((resolve) => {
          stalePending = resolve;
        });
      }
      return Promise.resolve({ list: [billOf({ id: 2, studentName: '新月份学生' })], total: 1 });
    });

    const page = pageAtDecember();
    page.onShow();
    await flushAsync();

    page.onPrevMonth();
    await flushAll();
    expect(page.data.month).toBe('2026-11');
    expect(page.data.bills[0].studentName).toBe('新月份学生');

    // 旧月份请求此刻才回来：必须被丢弃
    (stalePending as unknown as (v: { list: Bill[]; total: number }) => void)({
      list: [billOf({ id: 1, studentName: '旧月份学生' })],
      total: 1
    });
    await flushAll();
    expect(page.data.bills[0].studentName).toBe('新月份学生');
  });
});

describe('pages/bills 详情面板', () => {
  test('点击行拉详情并格式化金额、明细与折价行', async () => {
    detailMock.mockResolvedValue(
      detailOf({
        totalAmount: 115000,
        deductionTotal: 5000,
        items: [
          {
            id: 1,
            subjectId: 1,
            subjectName: '语文',
            itemType: 'NORMAL',
            itemTypeLabel: '本月课时',
            sourceMonth: '2026-12',
            lessonCount: 8,
            unitPrice: 15000,
            subtotal: 120000
          }
        ],
        deductions: [
          {
            id: 1,
            lessonId: 9,
            subjectId: 1,
            subjectName: '语文',
            sourceMonth: '2026-12',
            sourceLessonDate: '2026-12-08',
            shortMinutes: 30,
            plannedMinutes: 120,
            deductionAmount: 5000
          }
        ]
      })
    );
    const page = pageAtDecember();
    page.onShow();
    await flushAll();

    page.onOpenDetail({ currentTarget: { dataset: { id: 1 } } });
    expect(page.data.detailLoading).toBe(true);
    await flushAll();

    expect(detailMock).toHaveBeenCalledWith(1);
    expect(page.data.detailLoading).toBe(false);
    expect(page.data.detail).toMatchObject({
      studentName: '小明',
      totalYuan: '1150',
      deductionYuan: '50'
    });
    expect(page.data.detail.items[0]).toMatchObject({
      subjectName: '语文',
      summary: '8 节 × ¥150',
      subtotalYuan: '1200'
    });
    expect(page.data.detail.deductions[0]).toMatchObject({
      date: '2026-12-08',
      shortMinutes: 30,
      amountYuan: '50'
    });

    page.onCloseDetail();
    expect(page.data.detail).toBeNull();
  });

  test('详情请求竞态：先点后返回的旧详情不覆盖最后一次点击', async () => {
    const pending: Record<number, (detail: BillDetail) => void> = {};
    detailMock.mockImplementation(
      (id: number) =>
        new Promise((resolve) => {
          pending[id] = resolve;
        })
    );
    const page = pageAtDecember();
    page.onShow();
    await flushAll();

    page.onOpenDetail({ currentTarget: { dataset: { id: 1 } } });
    page.onOpenDetail({ currentTarget: { dataset: { id: 2 } } });

    pending[2](detailOf({ id: 2, studentName: '第二次点击' }));
    await flushAll();
    expect(page.data.detail.studentName).toBe('第二次点击');

    pending[1](detailOf({ id: 1, studentName: '第一次点击' }));
    await flushAll();
    expect(page.data.detail.studentName).toBe('第二次点击');
  });

  test('无 id 的点击忽略；详情失败结束 loading 不弹详情', async () => {
    detailMock.mockRejectedValue(new Error('网络错误'));
    const page = pageAtDecember();
    page.onShow();
    await flushAll();
    detailMock.mockClear();

    page.onOpenDetail({ currentTarget: { dataset: {} } });
    expect(detailMock).not.toHaveBeenCalled();

    page.onOpenDetail({ currentTarget: { dataset: { id: 5 } } });
    await flushAll();
    expect(page.data.detailLoading).toBe(false);
    expect(page.data.detail).toBeNull();
  });
});
