import { computed, onMounted, reactive, ref, watch } from 'vue';
import type { Ref } from 'vue';
import { getPaidMonthBills } from '@/api/billing';
import { cleanParams } from '@/api/request';
import {
  getWorkbenchMissedLessons,
  getWorkbenchMonthLessons,
  getWorkbenchMonthSummary,
  getWorkbenchOverview,
} from '@/api/workbench';
import { useSubjectsStore } from '@/stores/subjects';
import type { BillPaidMonthVO, RefundPendingVO } from '@/types/billing';
import type { LessonActionTarget } from '@/types/lesson';
import type {
  WorkbenchMissedLessonsVO,
  WorkbenchMonthLessonsVO,
  WorkbenchMonthSummaryVO,
  WorkbenchOverviewVO,
} from '@/types/workbench';
import { addDays, currentMonth, monthLabel, todayStr, weekdayLabel } from '@/utils/date';
import { formatYuan } from '@/utils/money';
import type { DetailTab, TopView } from './useWorkbenchView';
import { toActionTarget } from '../workbenchLogic';

const DEFAULT_PAGE_SIZE = 10;

const summaryBarWidth = (value: number, max: number): string => {
  if (!max) return '0%';
  return `${Math.max(value > 0 ? 4 : 0, Math.round((value / max) * 100))}%`;
};
/** 学生姓名为空时列表文本用占位符，头像仍照常渲染。 */
const studentNameText = (name: string | null | undefined): string => name?.trim() || '未命名学生';

/** 今日总览与待办侧栏的原始数据加载 */
const useWorkbenchOverviewData = (selectedMonth: Ref<string>, selectedDate: Ref<string>) => {
  const overview = ref<WorkbenchOverviewVO | null>(null);
  const overviewLoading = ref(true);
  const overviewError = ref(false);
  const attentionMonthData = ref<WorkbenchMonthLessonsVO | null>(null);
  const attentionPendingLoading = ref(false);
  let overviewPromise: Promise<void> | null = null;
  let attentionSeq = 0;

  const loadOverview = async (): Promise<void> => {
    if (overviewPromise) return overviewPromise;
    overviewLoading.value = true;
    const task = (async (): Promise<void> => {
      try {
        overview.value = await getWorkbenchOverview(
          cleanParams({ date: selectedDate.value || undefined }),
        );
        overviewError.value = false;
        if (!selectedMonth.value) selectedMonth.value = overview.value.month;
      } catch {
        overviewError.value = true;
        if (!selectedMonth.value) selectedMonth.value = currentMonth();
      } finally {
        overviewLoading.value = false;
      }
    })();
    overviewPromise = task;
    try {
      await task;
    } finally {
      if (overviewPromise === task) overviewPromise = null;
    }
  };

  const shiftDate = (delta: number): void => {
    const base = overview.value?.date ?? todayStr();
    const next = addDays(base, delta);
    selectedDate.value = next === todayStr() ? '' : next;
    void loadOverview();
  };

  const resetToToday = (): void => {
    if (!selectedDate.value) return;
    selectedDate.value = '';
    void loadOverview();
  };

  const loadAttentionPending = async (): Promise<void> => {
    const month = overview.value?.month;
    if (!month) return;
    const seq = ++attentionSeq;
    attentionPendingLoading.value = true;
    try {
      const res = await getWorkbenchMonthLessons({ month, page: 1, size: 100 });
      if (seq !== attentionSeq) return;
      attentionMonthData.value = res;
    } finally {
      if (seq === attentionSeq) attentionPendingLoading.value = false;
    }
  };

  return {
    overview, selectedDate, overviewLoading, overviewError,
    attentionMonthData, attentionPendingLoading,
    loadOverview, shiftDate, resetToToday, loadAttentionPending,
  };
};

/** 总览派生的今日课程统计与待办计数 */
const useWorkbenchDerived = (
  overview: Ref<WorkbenchOverviewVO | null>,
  attentionMonthData: Ref<WorkbenchMonthLessonsVO | null>,
  selectedDate: Ref<string>,
) => {
  const stats = computed(() => overview.value?.stats ?? null);
  const todayLessons = computed(() => overview.value?.todayLessons ?? []);
  const missedCount = computed(() => stats.value?.missedCount ?? 0);
  const legacyPendingCount = computed(() => stats.value?.legacyPendingCount ?? 0);
  const deferredPendingCount = computed(() => stats.value?.deferredPendingCount ?? 0);
  const pausedStudentCount = computed(() => stats.value?.pausedStudentCount ?? 0);
  const todayDone = computed(
    () => todayLessons.value.filter((l) => l.status === 'COMPLETED' || l.status === 'PARTIAL').length,
  );
  const todayOperableCount = computed(() => todayLessons.value.filter((l) => l.operable).length);
  const todayPendingCount = computed(
    () => todayLessons.value.filter((l) => l.status === 'PENDING' && !l.pausedPending).length,
  );
  const attentionPendingCount = computed(() =>
    Math.max(0, (stats.value?.monthPendingCount ?? 0) - todayPendingCount.value),
  );
  const attentionPendingLessons = computed(() =>
    (attentionMonthData.value?.lessons ?? []).filter(
      (l) =>
        l.status === 'PENDING' &&
        !l.pausedPending &&
        l.lessonDate !== overview.value?.date &&
        (!overview.value?.date || l.lessonDate <= overview.value.date),
    ),
  );
  const attentionTotal = computed(
    () =>
      attentionPendingCount.value +
      missedCount.value +
      (overview.value?.todos?.length ?? 0) +
      legacyPendingCount.value +
      deferredPendingCount.value +
      pausedStudentCount.value,
  );
  const isSelectedToday = computed(() => !selectedDate.value || selectedDate.value === todayStr());
  const dayLabel = computed(() => (isSelectedToday.value ? '今天' : '当天'));
  const todayHeading = computed(() => {
    if (!overview.value?.date) return '今日课程';
    const [, m, d] = overview.value.date.split('-');
    return `${Number(m)}月${Number(d)}日，${weekdayLabel(overview.value.date)}`;
  });
  const todayMonthPendingHint = computed(() => {
    if (!overview.value) return '';
    return `${dayLabel.value} ${todayLessons.value.length} 节课 · 已记录 ${todayDone.value} 节`;
  });

  return {
    stats, todayLessons, missedCount, legacyPendingCount, deferredPendingCount,
    pausedStudentCount, todayDone, todayOperableCount, todayPendingCount,
    attentionPendingCount, attentionPendingLessons, attentionTotal,
    isSelectedToday, dayLabel, todayHeading, todayMonthPendingHint,
  };
};

/** 月度概况（摘要、近月趋势） */
const useWorkbenchSummaryData = (selectedMonth: Ref<string>) => {
  const summary = ref<WorkbenchMonthSummaryVO | null>(null);
  const summaryLoading = ref(false);
  const summaryError = ref(false);
  let summarySeq = 0;

  const loadSummary = async (): Promise<void> => {
    const month = selectedMonth.value;
    if (!month) return;
    const seq = ++summarySeq;
    summaryLoading.value = true;
    summaryError.value = false;
    try {
      const res = await getWorkbenchMonthSummary({ month });
      if (seq !== summarySeq) return;
      summary.value = res;
      summaryError.value = false;
    } catch {
      if (seq === summarySeq) summaryError.value = true;
    } finally {
      if (seq === summarySeq) summaryLoading.value = false;
    }
  };

  const summaryMonthText = computed(() => {
    const m = Number(selectedMonth.value.split('-')[1] ?? 0);
    return m ? `${m}月` : '';
  });
  const trendRows = computed(() => [...(summary.value?.trend ?? [])].reverse());
  const trendPeriod = computed(() => {
    const rows = summary.value?.trend ?? [];
    if (!rows.length) return '';
    return `${monthLabel(rows[0]?.month)} — ${monthLabel(rows[rows.length - 1]?.month)}`;
  });
  const taughtMax = (): number => Math.max(1, ...(summary.value?.trend ?? []).map((r) => r.taughtCount));
  const amountMax = (): number => Math.max(1, ...(summary.value?.trend ?? []).map((r) => r.receivedAmount));
  const invalidate = (): void => {
    summarySeq += 1;
    summaryLoading.value = false;
    summary.value = null;
    summaryError.value = false;
  };

  return {
    summary, summaryLoading, summaryError, loadSummary, invalidate,
    summaryMonthText, trendRows, trendPeriod, taughtMax, amountMax,
  };
};

/** 切换月份时清空明细与账单并在途请求作废 */
const resetMonthDetails = (refs: {
  monthLoading: Ref<boolean>;
  billLoading: Ref<boolean>;
  monthData: Ref<WorkbenchMonthLessonsVO | null>;
  monthError: Ref<boolean>;
  billData: Ref<BillPaidMonthVO | null>;
  billError: Ref<boolean>;
  monthPage: Ref<number>;
  billPage: Ref<number>;
}): void => {
  refs.monthLoading.value = false;
  refs.billLoading.value = false;
  refs.monthData.value = null;
  refs.monthError.value = false;
  refs.billData.value = null;
  refs.billError.value = false;
  refs.monthPage.value = 1;
  refs.billPage.value = 1;
};

/** 月度明细与账单的角标、标题及当前账单行 */
const useMonthDetailsBadges = (
  selectedMonth: Ref<string>,
  summary: Ref<WorkbenchMonthSummaryVO | null>,
  monthData: Ref<WorkbenchMonthLessonsVO | null>,
  billData: Ref<BillPaidMonthVO | null>,
) => ({
  monthLabelText: computed(() => monthLabel(selectedMonth.value) || '月度概况'),
  monthCountBadge: computed(() => {
    if (monthData.value?.month === selectedMonth.value) return monthData.value.total;
    if (summary.value?.month === selectedMonth.value) return summary.value.scheduledCount;
    return '—';
  }),
  billCountBadge: computed(() => {
    if (billData.value?.month === selectedMonth.value) return billData.value.total;
    if (summary.value?.month === selectedMonth.value) return summary.value.receivedCount;
    return '—';
  }),
  billRows: computed(() =>
    billData.value?.month === selectedMonth.value ? billData.value.bills : [],
  ),
});

/** 月度课次明细与实收账单（含学科筛选与分页） */
const useWorkbenchMonthDetails = (
  selectedMonth: Ref<string>,
  summary: Ref<WorkbenchMonthSummaryVO | null>,
) => {
  const monthData = ref<WorkbenchMonthLessonsVO | null>(null);
  const monthLoading = ref(false);
  const monthError = ref(false);
  const billData = ref<BillPaidMonthVO | null>(null);
  const billLoading = ref(false);
  const billError = ref(false);
  const monthSubjectId = ref(0);
  const monthPage = ref(1);
  const billPage = ref(1);
  const monthSize = ref(DEFAULT_PAGE_SIZE);
  const billSize = ref(DEFAULT_PAGE_SIZE);
  let monthSeq = 0;
  let billSeq = 0;

  const detailsRefs = {
    monthLoading, billLoading, monthData, monthError,
    billData, billError, monthPage, billPage,
  };

  const loadMonthLessons = async (page = monthPage.value): Promise<void> => {
    const month = selectedMonth.value;
    if (!month) return;
    const nextPage = Math.max(1, page);
    monthPage.value = nextPage;
    const seq = ++monthSeq;
    monthLoading.value = true;
    monthError.value = false;
    try {
      const res = await getWorkbenchMonthLessons(
        cleanParams({
          month,
          subjectId: monthSubjectId.value || undefined,
          includeDead: false,
          page: nextPage,
          size: monthSize.value,
        }),
      );
      if (seq !== monthSeq) return;
      monthData.value = res;
      monthError.value = false;
    } catch {
      if (seq === monthSeq) monthError.value = true;
    } finally {
      if (seq === monthSeq) monthLoading.value = false;
    }
  };

  const loadMonthBills = async (page = billPage.value): Promise<void> => {
    const month = selectedMonth.value;
    if (!month) return;
    const nextPage = Math.max(1, page);
    billPage.value = nextPage;
    const seq = ++billSeq;
    billLoading.value = true;
    billError.value = false;
    try {
      const res = await getPaidMonthBills({ month, page: nextPage, size: billSize.value });
      if (seq !== billSeq) return;
      billData.value = res;
      billError.value = false;
    } catch {
      if (seq === billSeq) billError.value = true;
    } finally {
      if (seq === billSeq) billLoading.value = false;
    }
  };

  const onSubjectChange = async (id: number | string): Promise<void> => {
    monthSubjectId.value = Number(id);
    monthPage.value = 1;
    await loadMonthLessons(1);
  };
  const onMonthSizeChange = (): void => {
    monthPage.value = 1;
    void loadMonthLessons(1);
  };
  const onBillSizeChange = (): void => {
    billPage.value = 1;
    void loadMonthBills(1);
  };

  const badges = useMonthDetailsBadges(selectedMonth, summary, monthData, billData);
  const invalidate = (): void => {
    monthSeq += 1;
    billSeq += 1;
    resetMonthDetails(detailsRefs);
  };

  return {
    monthData, monthLoading, monthError, billData, billLoading, billError,
    monthSubjectId, monthPage, billPage, monthSize, billSize,
    loadMonthLessons, loadMonthBills, onSubjectChange, onMonthSizeChange, onBillSizeChange,
    ...badges, invalidate,
  };
};

/** 上月漏点抽屉数据与分页 */
const useWorkbenchMissedData = () => {
  const missedData = ref<WorkbenchMissedLessonsVO | null>(null);
  const missedLoading = ref(false);
  const missedError = ref(false);
  const missedPage = ref(1);
  const missedSize = ref(DEFAULT_PAGE_SIZE);
  const missedDrawer = ref(false);
  let missedSeq = 0;

  const loadMissedLessons = async (page = missedPage.value): Promise<void> => {
    const nextPage = Math.max(1, page);
    missedPage.value = nextPage;
    const seq = ++missedSeq;
    missedLoading.value = true;
    missedError.value = false;
    try {
      missedData.value = await getWorkbenchMissedLessons({ page: nextPage, size: missedSize.value });
      if (seq !== missedSeq) return;
      missedError.value = false;
    } catch {
      if (seq === missedSeq) missedError.value = true;
    } finally {
      if (seq === missedSeq) missedLoading.value = false;
    }
  };

  const onMissedSizeChange = (): void => {
    missedPage.value = 1;
    void loadMissedLessons(1);
  };
  const openMissed = (): void => {
    missedDrawer.value = true;
    if (!missedData.value) void loadMissedLessons(1);
  };

  return {
    missedData, missedLoading, missedError, missedPage, missedSize, missedDrawer,
    loadMissedLessons, onMissedSizeChange, openMissed,
  };
};

/** 办理动作与详情弹窗状态 */
const useWorkbenchDialogStates = () => ({
  completeState: reactive<{ visible: boolean; target: LessonActionTarget | null }>({
    visible: false, target: null,
  }),
  partialState: reactive<{ visible: boolean; target: LessonActionTarget | null }>({
    visible: false, target: null,
  }),
  leaveState: reactive<{ visible: boolean; target: LessonActionTarget | null }>({
    visible: false, target: null,
  }),
  batchState: reactive<{ visible: boolean; action: 'COMPLETED' | 'LEAVE'; lessonIds: number[] }>({
    visible: false, action: 'COMPLETED', lessonIds: [],
  }),
  transferState: reactive<{ visible: boolean; todo: RefundPendingVO | null; loading: boolean }>({
    visible: false, todo: null, loading: false,
  }),
  billDetailState: reactive<{ visible: boolean; billId: number | null }>({
    visible: false, billId: null,
  }),
});

/** 视图切换时按需补拉漏点、待办、月度摘要与明细 */
const registerModelWatchers = (deps: {
  activeView: Ref<TopView>;
  detailTab: Ref<DetailTab>;
  selectedMonth: Ref<string>;
  overviewData: ReturnType<typeof useWorkbenchOverviewData>;
  summaryData: ReturnType<typeof useWorkbenchSummaryData>;
  details: ReturnType<typeof useWorkbenchMonthDetails>;
  missed: ReturnType<typeof useWorkbenchMissedData>;
}): void => {
  const { activeView, detailTab, selectedMonth, overviewData, summaryData, details, missed } = deps;
  watch(activeView, (viewName) => {
    if (viewName === 'today' && !missed.missedData.value && !missed.missedLoading.value)
      void missed.loadMissedLessons(1);
  }, { immediate: true });

  watch(
    [activeView, () => overviewData.overview.value?.month],
    ([viewName, month]) => {
      if (viewName === 'today' && month && overviewData.attentionMonthData.value?.month !== month)
        void overviewData.loadAttentionPending();
    },
    { immediate: true },
  );

  watch(
    [activeView, detailTab, selectedMonth],
    ([viewName, tab, month]) => {
      if (!month) return;
      if (viewName === 'overview' || viewName === 'detail') {
        if (summaryData.summary.value?.month !== month && !summaryData.summaryLoading.value)
          void summaryData.loadSummary();
      }
      if (viewName === 'detail' && tab === 'course') {
        if (details.monthData.value?.month !== month && !details.monthLoading.value)
          void details.loadMonthLessons(details.monthPage.value);
      } else if (viewName === 'detail' && tab === 'bill') {
        if (details.billData.value?.month !== month && !details.billLoading.value)
          void details.loadMonthBills(details.billPage.value);
      }
    },
    { immediate: true },
  );

};

/** 工作台数据模型：各领域 hook 的组合与跨视图加载编排 */
export const useWorkbenchModel = (view: {
  activeView: Ref<TopView>;
  detailTab: Ref<DetailTab>;
}) => {
  const { activeView, detailTab } = view;
  const subjectsStore = useSubjectsStore();
  const selectedMonth = ref('');
  const selectedDate = ref('');
  const todayPanelRef = ref<HTMLElement | null>(null);

  const overviewData = useWorkbenchOverviewData(selectedMonth, selectedDate);
  const derived = useWorkbenchDerived(overviewData.overview, overviewData.attentionMonthData, selectedDate);
  const summaryData = useWorkbenchSummaryData(selectedMonth);
  const details = useWorkbenchMonthDetails(selectedMonth, summaryData.summary);
  const missed = useWorkbenchMissedData();
  const dialogs = useWorkbenchDialogStates();

  const showAttentionAside = computed(
    () => overviewData.overviewLoading.value || overviewData.attentionPendingLoading.value || derived.attentionTotal.value > 0,
  );
  const transferHint = computed(() => {
    const t = dialogs.transferState.todo;
    if (!t) return '';
    return `${t.studentName} · ${t.subjectName} · ${monthLabel(t.sourceMonth)} 折价 ${formatYuan(t.amount)}`;
  });
  const currentRealMonth = computed(() => currentMonth());

  const setSelectedMonth = (month: string): void => {
    if (!month || month === selectedMonth.value) return;
    // 切换月份时先作废在途响应，避免旧月份数据覆盖新月份。
    summaryData.invalidate();
    details.invalidate();
    selectedMonth.value = month;
  };

  const refreshAll = async (): Promise<void> => {
    await overviewData.loadOverview();
    const jobs: Promise<void>[] = [missed.loadMissedLessons(missed.missedPage.value)];
    if (activeView.value === 'today' && overviewData.overview.value?.month) {
      jobs.push(overviewData.loadAttentionPending());
    } else {
      // 不在今日页时不在后台刷新摘要；回到今日时由视图 watcher 补拉最新待处理。
      overviewData.attentionMonthData.value = null;
    }
    if (summaryData.summary.value?.month === selectedMonth.value) jobs.push(summaryData.loadSummary());
    if (details.monthData.value?.month === selectedMonth.value)
      jobs.push(details.loadMonthLessons(details.monthPage.value));
    if (details.billData.value?.month === selectedMonth.value)
      jobs.push(details.loadMonthBills(details.billPage.value));
    await Promise.allSettled(jobs);
  };

  onMounted(async () => {
    await subjectsStore.loadEnabled();
    await overviewData.loadOverview();
    if (activeView.value === 'today' && !missed.missedData.value) void missed.loadMissedLessons(1);
  });

  registerModelWatchers({ activeView, detailTab, selectedMonth, overviewData, summaryData, details, missed });

  return {
    ...overviewData,
    ...derived,
    ...summaryData,
    ...details,
    ...missed,
    ...dialogs,
    selectedMonth,
    selectedDate,
    todayPanelRef,
    showAttentionAside,
    transferHint,
    currentRealMonth,
    summaryBarWidth,
    studentNameText,
    toActionTarget,
    setSelectedMonth,
    refreshAll,
  };
};

export type WorkbenchModel = ReturnType<typeof useWorkbenchModel>;
