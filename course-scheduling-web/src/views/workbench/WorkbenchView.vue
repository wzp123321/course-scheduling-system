<script setup lang="ts">
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  reactive,
  ref,
  watch,
} from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { ArrowLeft, ArrowRight } from "@element-plus/icons-vue";
import { getPaidMonthBills, transferRefundPending } from "@/api/billing";
import { ApiError } from "@/api/error";
import { cleanParams } from "@/api/request";
import { getLesson } from "@/api/lesson";
import {
  getWorkbenchMissedLessons,
  getWorkbenchMonthLessons,
  getWorkbenchMonthSummary,
  getWorkbenchOverview,
} from "@/api/workbench";
import OpConfirmDialog from "@/components/OpConfirmDialog.vue";
import CompleteLessonDialog from "@/components/lesson/CompleteLessonDialog.vue";
import LeaveLessonDialog from "@/components/lesson/LeaveLessonDialog.vue";
import PartialLessonDialog from "@/components/lesson/PartialLessonDialog.vue";
import BillDetailDialog from "@/views/admin/billing/BillDetailDialog.vue";
import { useSubjectsStore } from "@/stores/subjects";
import { useAgentContextStore } from "@/stores/agentContext";
import type { BillPaidMonthVO, RefundPendingVO } from "@/types/billing";
import type { OpConfirmPayload } from "@/types/common";
import type { LessonActionTarget } from "@/types/lesson";
import type {
  WorkbenchLessonVO,
  WorkbenchMissedLessonsVO,
  WorkbenchMonthLessonsVO,
  WorkbenchMonthSummaryVO,
  WorkbenchOverviewVO,
} from "@/types/workbench";
import {
  addDays,
  addMonths,
  currentMonth,
  monthLabel,
  todayStr,
  weekdayLabel,
} from "@/utils/date";
import {
  dateQuery,
  monthQuery,
  positiveIdQuery,
  singleQueryValue,
  stripGuideQuery,
} from "@/utils/agent";
import { formatYuan } from "@/utils/money";
import AttentionPanel from "./components/AttentionPanel.vue";
import AttendancePanel from "./components/AttendancePanel.vue";
import MissedLessonsPanel from "./components/MissedLessonsPanel.vue";
import MonthLessonsPanel from "./components/MonthLessonsPanel.vue";
import TodayLessonsPanel from "./components/TodayLessonsPanel.vue";
import StudentsDirectory from "./components/StudentsDirectory.vue";
import { toActionTarget } from "./workbenchLogic";

/**
 * 教师工作台：今日课程、月度概况、月度明细、学生与课程。
 * 月度口径：已上/已排按 lesson_date，实收按 paid_date；办理动作仍以服务端 operable 为准。
 */
type TopView = "today" | "overview" | "detail" | "students";
type DetailTab = "course" | "bill" | "attendance";
type DetailView = "detail-course" | "detail-bill" | "detail-attendance";

const router = useRouter();
const route = useRoute();
const subjectsStore = useSubjectsStore();
const agentContext = useAgentContextStore();
const CONTEXT_OWNER = "workbench-home";
const PAGE_SIZE = 10;

const rawView = computed(() => singleQueryValue(route.query.view) ?? "today");
const activeView = computed<TopView>(() => {
  if (rawView.value === "overview" || rawView.value === "students") {
    return rawView.value;
  }
  if (rawView.value.startsWith("detail")) return "detail";
  return "today";
});
const detailTab = computed<DetailTab>(() => {
  if (rawView.value === "detail-bill") return "bill";
  if (rawView.value === "detail-attendance") return "attendance";
  return "course";
});

const overview = ref<WorkbenchOverviewVO | null>(null);
const selectedDate = ref("");
const overviewLoading = ref(true);
const overviewError = ref(false);
const selectedMonth = ref("");
const summary = ref<WorkbenchMonthSummaryVO | null>(null);
const summaryLoading = ref(false);
const summaryError = ref(false);
const monthData = ref<WorkbenchMonthLessonsVO | null>(null);
const monthLoading = ref(false);
const monthError = ref(false);
const billData = ref<BillPaidMonthVO | null>(null);
const billLoading = ref(false);
const billError = ref(false);
const missedData = ref<WorkbenchMissedLessonsVO | null>(null);
const missedLoading = ref(false);
const missedError = ref(false);
const attentionMonthData = ref<WorkbenchMonthLessonsVO | null>(null);
const attentionPendingLoading = ref(false);
const monthSubjectId = ref(0);
const monthPage = ref(1);
const billPage = ref(1);
const missedPage = ref(1);
const missedDrawer = ref(false);
const todayPanelRef = ref<HTMLElement | null>(null);

let overviewPromise: Promise<void> | null = null;
let summarySeq = 0;
let monthSeq = 0;
let billSeq = 0;
let missedSeq = 0;
let attentionSeq = 0;

const completeState = reactive<{
  visible: boolean;
  target: LessonActionTarget | null;
}>({ visible: false, target: null });
const partialState = reactive<{
  visible: boolean;
  target: LessonActionTarget | null;
}>({ visible: false, target: null });
const leaveState = reactive<{
  visible: boolean;
  target: LessonActionTarget | null;
}>({ visible: false, target: null });
const transferState = reactive<{
  visible: boolean;
  todo: RefundPendingVO | null;
  loading: boolean;
}>({ visible: false, todo: null, loading: false });
const billDetailState = reactive<{ visible: boolean; billId: number | null }>({
  visible: false,
  billId: null,
});

const stats = computed(() => overview.value?.stats ?? null);
const todayLessons = computed(() => overview.value?.todayLessons ?? []);
const missedCount = computed(() => stats.value?.missedCount ?? 0);
const todayDone = computed(
  () =>
    todayLessons.value.filter(
      (l) => l.status === "COMPLETED" || l.status === "PARTIAL",
    ).length,
);
const todayOperableCount = computed(
  () => todayLessons.value.filter((l) => l.operable).length,
);
const todayPendingCount = computed(
  () =>
    todayLessons.value.filter(
      (l) => l.status === "PENDING" && !l.pausedPending,
    ).length,
);
const attentionPendingCount = computed(() =>
  Math.max(0, (stats.value?.monthPendingCount ?? 0) - todayPendingCount.value),
);
const attentionPendingLessons = computed(() =>
  (attentionMonthData.value?.lessons ?? []).filter(
    (l) =>
      l.status === "PENDING" &&
      !l.pausedPending &&
      l.lessonDate !== overview.value?.date &&
      (!overview.value?.date || l.lessonDate <= overview.value.date),
  ),
);

const isSelectedToday = computed(
  () => !selectedDate.value || selectedDate.value === todayStr(),
);
const dayLabel = computed(() => (isSelectedToday.value ? "今天" : "当天"));
const todayHeading = computed(() => {
  if (!overview.value?.date) return "今日课程";
  const [, m, d] = overview.value.date.split("-");
  return `${Number(m)}月${Number(d)}日，${weekdayLabel(overview.value.date)}`;
});
const todayMonthPendingHint = computed(() => {
  if (!overview.value) return "";
  return `${dayLabel.value} ${todayLessons.value.length} 节课 · 已记录 ${todayDone.value} 节`;
});
const transferHint = computed(() => {
  const t = transferState.todo;
  if (!t) return "";
  return `${t.studentName} · ${t.subjectName} · ${monthLabel(t.sourceMonth)} 折价 ${formatYuan(t.amount)}`;
});

const monthLabelText = computed(
  () => monthLabel(selectedMonth.value) || "月度概况",
);
const summaryMonthText = computed(() => {
  const m = Number(selectedMonth.value.split("-")[1] ?? 0);
  return m ? `${m}月` : "";
});
const trendRows = computed(() =>
  [...(summary.value?.trend ?? [])].reverse(),
);
const trendPeriod = computed(() => {
  const rows = summary.value?.trend ?? [];
  if (!rows.length) return "";
  return `${monthLabel(rows[0]?.month)} — ${monthLabel(rows[rows.length - 1]?.month)}`;
});
const currentRealMonth = computed(() => currentMonth());

const monthCountBadge = computed(() => {
  if (monthData.value?.month === selectedMonth.value)
    return monthData.value.total;
  if (summary.value?.month === selectedMonth.value)
    return summary.value.scheduledCount;
  return "—";
});
const billCountBadge = computed(() => {
  if (billData.value?.month === selectedMonth.value) return billData.value.total;
  if (summary.value?.month === selectedMonth.value)
    return summary.value.receivedCount;
  return "—";
});
const monthTotalPages = computed(() =>
  Math.max(1, Math.ceil((monthData.value?.total ?? 0) / PAGE_SIZE)),
);
const billTotalPages = computed(() =>
  Math.max(1, Math.ceil((billData.value?.total ?? 0) / PAGE_SIZE)),
);
const missedTotalPages = computed(() =>
  Math.max(1, Math.ceil((missedData.value?.total ?? 0) / PAGE_SIZE)),
);
const billRows = computed(() =>
  billData.value?.month === selectedMonth.value ? billData.value.bills : [],
);

function summaryBarWidth(value: number, max: number): string {
  if (!max) return "0%";
  return `${Math.max(value > 0 ? 4 : 0, Math.round((value / max) * 100))}%`;
}
function taughtMax(): number {
  return Math.max(1, ...(summary.value?.trend ?? []).map((r) => r.taughtCount));
}
function amountMax(): number {
  return Math.max(1, ...(summary.value?.trend ?? []).map((r) => r.receivedAmount));
}

async function loadOverview(): Promise<void> {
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
}

function shiftDate(delta: number): void {
  const base = overview.value?.date ?? todayStr();
  const next = addDays(base, delta);
  selectedDate.value = next === todayStr() ? "" : next;
  void loadOverview();
}

function resetToToday(): void {
  if (!selectedDate.value) return;
  selectedDate.value = "";
  void loadOverview();
}

async function loadSummary(): Promise<void> {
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
}

async function loadMonthLessons(page = monthPage.value): Promise<void> {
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
        size: PAGE_SIZE,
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
}

async function loadMonthBills(page = billPage.value): Promise<void> {
  const month = selectedMonth.value;
  if (!month) return;
  const nextPage = Math.max(1, page);
  billPage.value = nextPage;
  const seq = ++billSeq;
  billLoading.value = true;
  billError.value = false;
  try {
    const res = await getPaidMonthBills({
      month,
      page: nextPage,
      size: PAGE_SIZE,
    });
    if (seq !== billSeq) return;
    billData.value = res;
    billError.value = false;
  } catch {
    if (seq === billSeq) billError.value = true;
  } finally {
    if (seq === billSeq) billLoading.value = false;
  }
}

async function loadMissedLessons(page = missedPage.value): Promise<void> {
  const nextPage = Math.max(1, page);
  missedPage.value = nextPage;
  const seq = ++missedSeq;
  missedLoading.value = true;
  missedError.value = false;
  try {
    missedData.value = await getWorkbenchMissedLessons({
      page: nextPage,
      size: PAGE_SIZE,
    });
    if (seq !== missedSeq) return;
    missedError.value = false;
  } catch {
    if (seq === missedSeq) missedError.value = true;
  } finally {
    if (seq === missedSeq) missedLoading.value = false;
  }
}

async function loadAttentionPending(): Promise<void> {
  const month = overview.value?.month;
  if (!month) return;
  const seq = ++attentionSeq;
  attentionPendingLoading.value = true;
  try {
    const res = await getWorkbenchMonthLessons({
      month,
      page: 1,
      size: 100,
    });
    if (seq !== attentionSeq) return;
    attentionMonthData.value = res;
  } finally {
    if (seq === attentionSeq) attentionPendingLoading.value = false;
  }
}

function setSelectedMonth(month: string): void {
  if (!month || month === selectedMonth.value) return;
  // 切换月份时先作废在途响应，避免旧月份数据覆盖新月份。
  summarySeq += 1;
  monthSeq += 1;
  billSeq += 1;
  summaryLoading.value = false;
  monthLoading.value = false;
  billLoading.value = false;
  selectedMonth.value = month;
  summary.value = null;
  summaryError.value = false;
  monthData.value = null;
  monthError.value = false;
  billData.value = null;
  billError.value = false;
  monthPage.value = 1;
  billPage.value = 1;
}

function shiftMonth(delta: number): void {
  const base = selectedMonth.value || currentMonth();
  setSelectedMonth(addMonths(base, delta));
}

async function setView(view: "today" | "overview" | DetailView | "students"): Promise<void> {
  // 切换视图时移除助手引导参数，避免引导在本页被路由变化重复执行。
  const rest = stripGuideQuery(route.query as Record<string, unknown>, [
    "intent",
    "lessonId",
    "date",
  ]);
  rest.view = view;
  await router.replace({ path: "/workbench", query: rest });
}

async function onSubjectChange(id: number | string): Promise<void> {
  monthSubjectId.value = Number(id);
  monthPage.value = 1;
  await loadMonthLessons(1);
}

async function refreshAll(): Promise<void> {
  await loadOverview();
  const jobs: Promise<void>[] = [loadMissedLessons(missedPage.value)];
  if (activeView.value === "today" && overview.value?.month) {
    jobs.push(loadAttentionPending());
  } else {
    // 不在今日页时不在后台刷新摘要；回到今日时由视图 watcher 补拉最新待处理。
    attentionMonthData.value = null;
  }
  if (summary.value?.month === selectedMonth.value) jobs.push(loadSummary());
  if (monthData.value?.month === selectedMonth.value)
    jobs.push(loadMonthLessons(monthPage.value));
  if (billData.value?.month === selectedMonth.value)
    jobs.push(loadMonthBills(billPage.value));
  await Promise.allSettled(jobs);
}

function openComplete(lesson: WorkbenchLessonVO): void {
  completeState.target = toActionTarget(lesson);
  completeState.visible = true;
}
function openPartial(lesson: WorkbenchLessonVO): void {
  partialState.target = toActionTarget(lesson);
  partialState.visible = true;
}
function openLeave(lesson: WorkbenchLessonVO): void {
  leaveState.target = toActionTarget(lesson);
  leaveState.visible = true;
}
function openTransfer(todo: RefundPendingVO): void {
  transferState.todo = todo;
  transferState.visible = true;
}
function openBillDetail(billId: number): void {
  billDetailState.billId = billId;
  billDetailState.visible = true;
}
function openMissed(): void {
  missedDrawer.value = true;
  if (!missedData.value) void loadMissedLessons(1);
}
function goMonthCourse(): void {
  void setView("detail-course");
}

async function onActionChanged(): Promise<void> {
  await refreshAll();
}

async function onTransferConfirm(payload: OpConfirmPayload): Promise<void> {
  const todo = transferState.todo;
  if (!todo || transferState.loading) return;
  transferState.loading = true;
  try {
    await transferRefundPending(todo.id, {
      remark: payload.remark,
      attachmentIds: payload.attachmentIds,
    });
    ElMessage.success(
      `已标记转账：${todo.studentName} ${formatYuan(todo.amount)}`,
    );
    transferState.visible = false;
    await refreshAll();
  } catch (err) {
    if (err instanceof ApiError && err.code === 42205) {
      transferState.visible = false;
      await refreshAll();
    }
  } finally {
    transferState.loading = false;
  }
}

onMounted(async () => {
  await subjectsStore.loadEnabled();
  await loadOverview();
  if (activeView.value === "today" && !missedData.value) void loadMissedLessons(1);
});

watch(
  activeView,
  (view) => {
    if (view === "today" && !missedData.value && !missedLoading.value)
      void loadMissedLessons(1);
  },
  { immediate: true },
);

watch(
  [activeView, () => overview.value?.month],
  ([view, month]) => {
    if (view === "today" && month && attentionMonthData.value?.month !== month)
      void loadAttentionPending();
  },
  { immediate: true },
);

watch(
  [activeView, detailTab, selectedMonth],
  ([view, tab, month]) => {
    if (!month) return;
    if (view === "overview" || view === "detail") {
      if (summary.value?.month !== month && !summaryLoading.value)
        void loadSummary();
    }
    if (view === "detail" && tab === "course") {
      if (monthData.value?.month !== month && !monthLoading.value)
        void loadMonthLessons(monthPage.value);
    } else if (view === "detail" && tab === "bill") {
      if (billData.value?.month !== month && !billLoading.value)
        void loadMonthBills(billPage.value);
    }
  },
  { immediate: true },
);

// ------------------------------ 助手：页面上下文登记（§10.6.1） ------------------------------
const guidedLessonId = ref<number | null>(null);

const contextLessonId = computed<number | null>(() => {
  if (completeState.visible && completeState.target)
    return completeState.target.lessonId;
  if (partialState.visible && partialState.target)
    return partialState.target.lessonId;
  if (leaveState.visible && leaveState.target)
    return leaveState.target.lessonId;
  return guidedLessonId.value;
});

watch(
  [() => overview.value?.date, () => overview.value?.month, contextLessonId],
  () => {
    agentContext.setPageContext(CONTEXT_OWNER, {
      routeName: "workbench-home",
      date: dateQuery(overview.value?.date) ?? undefined,
      month: monthQuery(overview.value?.month) ?? undefined,
      lessonId: contextLessonId.value ?? undefined,
    });
  },
  { immediate: true },
);
onBeforeUnmount(() => agentContext.clearPageContext(CONTEXT_OWNER));

// ------------------------------ 助手：引导 intent（§10.6.2） ------------------------------
const GUIDE_INVALID = "引导已失效，请在原页面重新办理";
const GUIDE_SCROLL_MAX_FRAMES = 20;
let guideFullPath = "";
let guideRunning = false;
let guideScrollRafId: number | null = null;

function cancelGuideScrollRetry(): void {
  if (guideScrollRafId !== null) {
    cancelAnimationFrame(guideScrollRafId);
    guideScrollRafId = null;
  }
}
onBeforeUnmount(cancelGuideScrollRetry);

async function clearGuideQuery(): Promise<void> {
  if (route.query.intent === undefined) return;
  const rest = stripGuideQuery(route.query as Record<string, unknown>, [
    "intent",
    "lessonId",
    "date",
  ]);
  await router.replace({ path: route.path, query: rest });
}

async function ensureWorkbenchDataLoaded(): Promise<void> {
  if (!overview.value) await loadOverview();
}

async function findMonthPageForLesson(lessonId: number): Promise<number | null> {
  let offset = 0;
  for (let apiPage = 1; apiPage <= 100; apiPage += 1) {
    const res = await getWorkbenchMonthLessons({
      month: selectedMonth.value,
      subjectId: monthSubjectId.value || undefined,
      includeDead: false,
      page: apiPage,
      size: 100,
    });
    const index = res.lessons.findIndex((l) => l.lessonId === lessonId);
    if (index >= 0) return Math.floor((offset + index) / PAGE_SIZE) + 1;
    offset += res.lessons.length;
    if (res.lessons.length === 0 || offset >= res.total) break;
  }
  return null;
}

async function findMissedPageForLesson(
  lessonId: number,
  month: string,
): Promise<number | null> {
  let offset = 0;
  for (let apiPage = 1; apiPage <= 100; apiPage += 1) {
    const res = await getWorkbenchMissedLessons({
      month,
      page: apiPage,
      size: 100,
    });
    const index = res.lessons.findIndex((l) => l.lessonId === lessonId);
    if (index >= 0) return Math.floor((offset + index) / PAGE_SIZE) + 1;
    offset += res.lessons.length;
    if (res.lessons.length === 0 || offset >= res.total) break;
  }
  return null;
}

async function scrollToGuided(
  lessonId: number,
  where: "today" | "month" | "missed",
): Promise<void> {
  await nextTick();
  const selector =
    where === "today"
      ? `.agent-guided-lesson[data-lesson-id="${lessonId}"]`
      : where === "missed"
        ? ".wbv-missed-content .agent-guided-lesson"
        : ".agent-guided-lesson";
  const root = where === "today" ? todayPanelRef.value : document;
  const row = root?.querySelector(selector) as HTMLElement | null;
  row?.scrollIntoView?.({ behavior: "smooth", block: "center" });
  // 表格/抽屉布局可能晚于单次 nextTick，等目标行有实际尺寸后再滚动一次。
  cancelGuideScrollRetry();
  if (row) {
    let frames = 0;
    const retryScroll = (): void => {
      guideScrollRafId = null;
      if (!row.isConnected) return;
      if (row.getBoundingClientRect().height > 0) {
        row.scrollIntoView?.({ behavior: "smooth", block: "center" });
        return;
      }
      if (++frames < GUIDE_SCROLL_MAX_FRAMES) {
        guideScrollRafId = requestAnimationFrame(retryScroll);
      }
    };
    guideScrollRafId = requestAnimationFrame(retryScroll);
  }
}

async function handleGuideIntent(): Promise<void> {
  const intent = singleQueryValue(route.query.intent);
  if (!intent) {
    guideFullPath = "";
    return;
  }
  if (intent !== "daily") return;
  const key = route.fullPath;
  if (guideRunning || key === guideFullPath) return;
  guideFullPath = key;
  guideRunning = true;
  try {
    const lessonId = positiveIdQuery(singleQueryValue(route.query.lessonId));
    const rawDate = singleQueryValue(route.query.date);
    const date = rawDate === null ? null : dateQuery(rawDate);
    if (lessonId === null || (rawDate !== null && date === null)) {
      ElMessage.warning(GUIDE_INVALID);
      return;
    }
    let detail: Awaited<ReturnType<typeof getLesson>>;
    try {
      detail = await getLesson(lessonId);
    } catch {
      ElMessage.warning(GUIDE_INVALID);
      return;
    }
    if (date !== null && detail.lessonDate && detail.lessonDate !== date) {
      ElMessage.warning(GUIDE_INVALID);
      return;
    }
    await ensureWorkbenchDataLoaded();
    const targetMonth = (detail.lessonDate ?? date ?? "").slice(0, 7);
    const monthNow = overview.value?.month ?? "";
    const inToday = todayLessons.value.some((l) => l.lessonId === lessonId);

    if (inToday) {
      guidedLessonId.value = lessonId;
      await setView("today");
      await scrollToGuided(lessonId, "today");
      return;
    }

    if (targetMonth && targetMonth === monthNow) {
      monthSubjectId.value = 0;
      setSelectedMonth(targetMonth);
      await setView("detail-course");
      const page = await findMonthPageForLesson(lessonId);
      if (page === null) {
        ElMessage.info(
          "该课次不在当前课程明细列表中，请切换到对应日期/列表后，按页面原有按钮办理",
        );
        return;
      }
      guidedLessonId.value = lessonId;
      await loadMonthLessons(page);
      await scrollToGuided(lessonId, "month");
      return;
    }

    if (targetMonth && monthNow && targetMonth === addMonths(monthNow, -1)) {
      await setView("today");
      missedDrawer.value = true;
      const page = await findMissedPageForLesson(lessonId, targetMonth);
      if (page === null) {
        ElMessage.info("该课次不在上月漏点列表中，请按页面原有入口继续办理");
        return;
      }
      guidedLessonId.value = lessonId;
      await loadMissedLessons(page);
      await scrollToGuided(lessonId, "missed");
      return;
    }

    ElMessage.info(
      "该课次不在当前日期或列表中，请切换到对应日期/列表后，按页面原有按钮办理",
    );
  } finally {
    guideRunning = false;
    await clearGuideQuery();
  }
}

watch(
  () => route.query,
  () => {
    if (singleQueryValue(route.query.view) === "missed") {
      missedDrawer.value = true;
    }
    void handleGuideIntent();
  },
  { immediate: true },
);
</script>

<template>
  <div class="wbv-page">
    <!-- 今日课程 -->
    <template v-if="activeView === 'today'">
      <header class="wbv-head">
        <div>
          <h1>{{ todayHeading }}</h1>
          <p class="wbv-sub">
            {{ todayMonthPendingHint
            }}<template v-if="todayOperableCount > 0">
              · <strong>{{ todayOperableCount }} 节待记录</strong>
            </template>
          </p>
        </div>
        <div class="wbv-date-nav" aria-label="切换日期">
          <button type="button" class="wbv-month-nav" aria-label="前一天" @click="shiftDate(-1)">
            <el-icon><ArrowLeft /></el-icon>
          </button>
          <button
            type="button"
            class="wbv-date-today"
            :class="{ active: isSelectedToday }"
            :disabled="isSelectedToday"
            @click="resetToToday"
          >
            今天
          </button>
          <button type="button" class="wbv-month-nav" aria-label="后一天" @click="shiftDate(1)">
            <el-icon><ArrowRight /></el-icon>
          </button>
        </div>
      </header>

      <div v-if="overviewError && !overview" class="wbv-error">
        <span>工作台数据加载失败，今日课表暂不可用</span>
        <button type="button" class="wbv-retry" :disabled="overviewLoading" @click="loadOverview">
          {{ overviewLoading ? "加载中…" : "重试" }}
        </button>
      </div>

      <template v-else>
        <div v-if="overviewError" class="wbv-error">
          <span>今日数据刷新失败，可能不是最新结果</span>
          <button type="button" class="wbv-retry" :disabled="overviewLoading" @click="loadOverview">重试</button>
        </div>
        <div class="wbv-today-grid">
          <div ref="todayPanelRef" class="wbv-today-main">
            <TodayLessonsPanel
              :lessons="todayLessons"
              :date="overview?.date ?? ''"
              :loading="overviewLoading"
              :guided-lesson-id="guidedLessonId"
              :day-label="dayLabel"
              @complete="openComplete"
              @partial="openPartial"
              @leave="openLeave"
            />
          </div>
          <aside class="wbv-today-aside">
            <AttentionPanel
              :pending-lessons="attentionPendingLessons"
              :pending-count="attentionPendingCount"
              :missed-lessons="missedData?.lessons ?? []"
              :missed-count="missedCount"
              :missed-month="missedData?.month"
              :todos="overview?.todos ?? []"
              :loading="overviewLoading || attentionPendingLoading"
              @open-month="goMonthCourse"
              @open-missed="openMissed"
              @transfer="openTransfer"
            />
          </aside>
        </div>
      </template>
    </template>

    <!-- 月度概况 -->
    <template v-else-if="activeView === 'overview'">
      <header class="wbv-head">
        <div>
          <div class="wbv-month-heading">
            <button type="button" class="wbv-month-nav" aria-label="上个月" @click="shiftMonth(-1)">
              <el-icon><ArrowLeft /></el-icon>
            </button>
            <h1>{{ monthLabelText }}</h1>
            <button type="button" class="wbv-month-nav" aria-label="下个月" @click="shiftMonth(1)">
              <el-icon><ArrowRight /></el-icon>
            </button>
          </div>
          <p class="wbv-sub">已上节数按课程日期归属，实收按实际收款日期归属</p>
        </div>
        <button type="button" class="wbv-text-cta" @click="goMonthCourse">
          查看本月明细 <el-icon :size="13"><ArrowRight /></el-icon>
        </button>
      </header>

      <div v-if="summaryError" class="wbv-error">
        <span>月度概况加载失败，请稍后重试</span>
        <button type="button" class="wbv-retry" :disabled="summaryLoading" @click="loadSummary">重试</button>
      </div>

      <div v-loading="summaryLoading" class="wbv-overview-body">
        <section class="wbv-card wbv-summary-band" aria-label="月度核心数字">
          <div class="wbv-sum-cell">
            <span class="wbv-sum-label">已上节数</span>
            <div class="wbv-sum-value">
              {{ summary?.taughtCount ?? "—" }}<span>节</span>
            </div>
            <p class="wbv-sum-meta">
              <strong>已排 {{ summary?.scheduledCount ?? "—" }} 节</strong> · 其中部分上课
              {{ summary?.partialCount ?? "—" }} 节
            </p>
          </div>
          <div class="wbv-sum-cell">
            <span class="wbv-sum-label">实收</span>
            <div class="wbv-sum-value wbv-sum-money">
              {{ summary ? formatYuan(summary.receivedAmount) : "—" }}
            </div>
            <p class="wbv-sum-meta">
              <strong>{{ summary?.receivedCount ?? "—" }} 笔已收</strong> · 收款日期在
              {{ summaryMonthText }}
            </p>
          </div>
        </section>

        <section class="wbv-card wbv-history-card">
          <header class="wbv-history-head">
            <div>
              <h2>近 6 个月</h2>
              <p>每月已上节数与实收</p>
            </div>
            <span class="wbv-trend-period">{{ trendPeriod }}</span>
          </header>
          <table class="wbv-history-table">
            <colgroup>
              <col style="width: 21%" />
              <col style="width: 39%" />
              <col style="width: 40%" />
            </colgroup>
            <thead>
              <tr>
                <th>月份</th>
                <th>已上节数</th>
                <th>实收</th>
              </tr>
            </thead>
            <tbody>
              <tr v-if="!trendRows.length">
                <td colspan="3" class="wbv-table-empty">
                  {{ summaryLoading ? "正在加载…" : "这个月还没有可对比的数据" }}
                </td>
              </tr>
              <tr
                v-for="row in trendRows"
                :key="row.month"
                :class="{ selected: row.month === selectedMonth }"
              >
                <td class="wbv-history-month">
                  <strong>{{ row.month }}</strong>
                  <span v-if="row.month === currentRealMonth">本月</span>
                  <span v-else-if="row.month === selectedMonth">所选</span>
                </td>
                <td>
                  <div class="wbv-bar-cell">
                    <span class="num">{{ row.taughtCount }} 节</span>
                    <span class="wbv-inline-bar">
                      <i :style="{ width: summaryBarWidth(row.taughtCount, taughtMax()) }" />
                    </span>
                  </div>
                </td>
                <td>
                  <div class="wbv-bar-cell">
                    <span class="num">{{ formatYuan(row.receivedAmount) }}</span>
                    <span class="wbv-inline-bar is-money">
                      <i :style="{ width: summaryBarWidth(row.receivedAmount, amountMax()) }" />
                    </span>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
          <div class="wbv-trend-notes">
            <span>已上节数 = 已完成 + 部分上课，每节计 1 节</span>
            <span>实收 = 已收收费单，按收款日期归属</span>
          </div>
        </section>
      </div>
    </template>

    <!-- 月度明细 -->
    <template v-else-if="activeView === 'detail'">
      <header class="wbv-head">
        <div>
          <div class="wbv-month-heading">
            <button type="button" class="wbv-month-nav" aria-label="上个月" @click="shiftMonth(-1)">
              <el-icon><ArrowLeft /></el-icon>
            </button>
            <h1>{{ monthLabelText }}</h1>
            <button type="button" class="wbv-month-nav" aria-label="下个月" @click="shiftMonth(1)">
              <el-icon><ArrowRight /></el-icon>
            </button>
          </div>
          <p class="wbv-sub">查找这个月的课程，或查看收款明细</p>
        </div>
        <button type="button" class="wbv-text-cta" @click="setView('overview')">
          回到月度概况 <el-icon :size="13"><ArrowRight /></el-icon>
        </button>
      </header>

      <section class="wbv-card wbv-detail-card">
        <div class="wbv-detail-top">
          <div class="wbv-subtabs" role="tablist" aria-label="月度明细类型">
            <button
              type="button"
              role="tab"
              class="wbv-subtab"
              :class="{ active: detailTab === 'course' }"
              :aria-selected="detailTab === 'course'"
              @click="setView('detail-course')"
            >
              课程明细 <span class="wbv-subcount">{{ monthCountBadge }}</span>
            </button>
            <button
              type="button"
              role="tab"
              class="wbv-subtab"
              :class="{ active: detailTab === 'bill' }"
              :aria-selected="detailTab === 'bill'"
              @click="setView('detail-bill')"
            >
              收费明细 <span class="wbv-subcount">{{ billCountBadge }}</span>
            </button>
            <button
              type="button"
              role="tab"
              class="wbv-subtab"
              :class="{ active: detailTab === 'attendance' }"
              :aria-selected="detailTab === 'attendance'"
              @click="setView('detail-attendance')"
            >
              上课情况
            </button>
          </div>
          <span class="wbv-detail-note">
            {{
              detailTab === "bill"
                ? "金额单位为人民币"
                : detailTab === "attendance"
                  ? "查看这个月的上课与请假记录"
                  : "已上 = 已完成 + 部分上课"
            }}
          </span>
        </div>

        <!-- 课程明细 -->
        <div v-if="detailTab === 'course'" class="wbv-detail-panel">
          <div class="wbv-toolbar">
            <div class="wbv-toolbar-left">
              <el-select
                :model-value="monthSubjectId"
                class="wbv-select"
                size="small"
                aria-label="按学科筛选"
                @update:model-value="onSubjectChange"
              >
                <el-option label="全部学科" :value="0" />
                <el-option
                  v-for="subject in subjectsStore.enabled"
                  :key="subject.id"
                  :label="subject.name"
                  :value="subject.id"
                />
              </el-select>
              <span class="wbv-filter-note">共 {{ monthData?.total ?? "—" }} 节</span>
            </div>
            <span class="wbv-filter-note">每节计 1 条 · 按日期倒序</span>
          </div>

          <div v-if="monthError" class="wbv-error wbv-error-inset">
            <span>课程明细加载失败，请稍后重试</span>
            <button
              type="button"
              class="wbv-retry"
              :disabled="monthLoading"
              @click="loadMonthLessons(monthPage)"
            >
              重试
            </button>
          </div>
          <template v-else>
            <MonthLessonsPanel
              :data="monthData"
              :loading="monthLoading"
              :guided-lesson-id="guidedLessonId"
              @complete="openComplete"
              @partial="openPartial"
              @leave="openLeave"
            />
            <div class="wbv-pager">
              <span>共 {{ monthData?.total ?? 0 }} 条 · 第 {{ monthPage }} 页</span>
              <div class="wbv-pager-btns">
                <button
                  type="button"
                  class="wbv-page-btn"
                  aria-label="上一页"
                  :disabled="monthPage <= 1 || monthLoading"
                  @click="loadMonthLessons(monthPage - 1)"
                >
                  <el-icon><ArrowLeft /></el-icon>
                </button>
                <span class="wbv-page-current">{{ monthPage }}</span>
                <button
                  type="button"
                  class="wbv-page-btn"
                  aria-label="下一页"
                  :disabled="monthPage >= monthTotalPages || monthLoading"
                  @click="loadMonthLessons(monthPage + 1)"
                >
                  <el-icon><ArrowRight /></el-icon>
                </button>
              </div>
            </div>
          </template>
        </div>

        <!-- 收费明细 -->
        <div v-else-if="detailTab === 'bill'" class="wbv-detail-panel">
          <div class="wbv-toolbar">
            <span class="wbv-filter-note">
              收款日期在 {{ monthLabelText }} 的已收收费单
            </span>
            <span class="wbv-filter-note">共 {{ billData?.total ?? "—" }} 笔</span>
          </div>

          <div v-if="billError" class="wbv-error wbv-error-inset">
            <span>收费明细加载失败，请稍后重试</span>
            <button
              type="button"
              class="wbv-retry"
              :disabled="billLoading"
              @click="loadMonthBills(billPage)"
            >
              重试
            </button>
          </div>
          <template v-else>
            <div v-loading="billLoading" class="wbv-bill-wrap">
              <table v-if="billRows.length" class="wbv-bill-table">
                <colgroup>
                  <col style="width: 20%" />
                  <col style="width: 17%" />
                  <col style="width: 21%" />
                  <col style="width: 17%" />
                  <col style="width: 10%" />
                  <col style="width: 15%" />
                </colgroup>
                <thead>
                  <tr>
                    <th>学生</th>
                    <th>账单月份</th>
                    <th>收款日期</th>
                    <th>金额</th>
                    <th>状态</th>
                    <th class="align-right">操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="bill in billRows" :key="bill.id">
                    <td>
                      <div class="wbv-bill-student">
                        <span class="wbv-bill-avatar">{{ bill.studentName.slice(0, 1) }}</span>
                        <strong>{{ bill.studentName }}</strong>
                      </div>
                    </td>
                    <td class="num">{{ bill.month }}</td>
                    <td class="num">{{ bill.paidDate ?? "—" }}</td>
                    <td class="num wbv-bill-amount">{{ formatYuan(bill.totalAmount) }}</td>
                    <td><span class="wbv-paid"><i />{{ bill.statusLabel }}</span></td>
                    <td class="align-right">
                      <button type="button" class="wbv-row-link" @click="openBillDetail(bill.id)">
                        查看收费单
                      </button>
                    </td>
                  </tr>
                </tbody>
              </table>
              <div v-else-if="!billLoading" class="wbv-table-empty wbv-bill-empty">
                这个月还没有已收收费单
              </div>
            </div>

            <div class="wbv-pager">
              <span>
                共 {{ billData?.total ?? 0 }} 笔<template v-if="billData">
                  · 合计 {{ formatYuan(billData.totalAmount) }}</template
                >
              </span>
              <div class="wbv-pager-btns">
                <button
                  type="button"
                  class="wbv-page-btn"
                  aria-label="上一页"
                  :disabled="billPage <= 1 || billLoading"
                  @click="loadMonthBills(billPage - 1)"
                >
                  <el-icon><ArrowLeft /></el-icon>
                </button>
                <span class="wbv-page-current">{{ billPage }}</span>
                <button
                  type="button"
                  class="wbv-page-btn"
                  aria-label="下一页"
                  :disabled="billPage >= billTotalPages || billLoading"
                  @click="loadMonthBills(billPage + 1)"
                >
                  <el-icon><ArrowRight /></el-icon>
                </button>
              </div>
            </div>
          </template>
        </div>

        <!-- 上课情况：保留原工作台能力，作为月度明细的第三类记录 -->
        <div v-else class="wbv-attendance-wrap">
          <!-- 等概况带回服务端月份后再挂载，避免直达该视图时先发一次无月份的请求。 -->
          <AttendancePanel v-if="selectedMonth" :key="selectedMonth" :initial-month="selectedMonth" />
        </div>
      </section>
    </template>

    <!-- 学生与课程 -->
    <StudentsDirectory v-else />

    <!-- 上月漏点：保留为今日待处理的补充抽屉 -->
    <el-drawer
      v-model="missedDrawer"
      title="上月漏点补记"
      size="620px"
      :append-to-body="false"
      class="wbv-missed-drawer"
    >
      <div class="wbv-missed-content">
        <p class="wbv-missed-note">
          上月漏点仍可按完成、部分上课或请假补记；补齐后会自动从列表移除，并重新进入月度统计。
        </p>
        <div v-if="missedError" class="wbv-error">
          <span>上月漏点加载失败，请稍后重试</span>
          <button
            type="button"
            class="wbv-retry"
            :disabled="missedLoading"
            @click="loadMissedLessons(missedPage)"
          >
            重试
          </button>
        </div>
        <template v-else>
          <MissedLessonsPanel
            :data="missedData"
            :loading="missedLoading"
            :guided-lesson-id="guidedLessonId"
            @complete="openComplete"
            @partial="openPartial"
            @leave="openLeave"
          />
          <div class="wbv-pager wbv-drawer-pager">
            <span>共 {{ missedData?.total ?? 0 }} 条 · 第 {{ missedPage }} 页</span>
            <div class="wbv-pager-btns">
              <button
                type="button"
                class="wbv-page-btn"
                aria-label="上一页"
                :disabled="missedPage <= 1 || missedLoading"
                @click="loadMissedLessons(missedPage - 1)"
              >
                <el-icon><ArrowLeft /></el-icon>
              </button>
              <span class="wbv-page-current">{{ missedPage }}</span>
              <button
                type="button"
                class="wbv-page-btn"
                aria-label="下一页"
                :disabled="missedPage >= missedTotalPages || missedLoading"
                @click="loadMissedLessons(missedPage + 1)"
              >
                <el-icon><ArrowRight /></el-icon>
              </button>
            </div>
          </div>
        </template>
      </div>
    </el-drawer>

    <CompleteLessonDialog
      v-model="completeState.visible"
      :lesson="completeState.target"
      @success="onActionChanged"
      @invalidated="onActionChanged"
    />
    <PartialLessonDialog
      v-model="partialState.visible"
      :lesson="partialState.target"
      @success="onActionChanged"
      @invalidated="onActionChanged"
    />
    <LeaveLessonDialog
      v-model="leaveState.visible"
      :lesson="leaveState.target"
      @success="onActionChanged"
      @invalidated="onActionChanged"
    />
    <OpConfirmDialog
      v-model="transferState.visible"
      title="未挂账退款 · 已转账"
      ok-text="确认已转账"
      :hint="transferHint"
      :loading="transferState.loading"
      @confirm="onTransferConfirm"
    />
    <BillDetailDialog v-model="billDetailState.visible" :bill-id="billDetailState.billId" />
  </div>
</template>

<style scoped>
.wbv-page {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 18px;
}
.wbv-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 24px;
  min-width: 0;
}
.wbv-head h1 {
  margin: 0;
  color: var(--wbv-text, #252a31);
  font-size: 22px;
  font-weight: 650;
  letter-spacing: -0.01em;
  line-height: 1.3;
}
.wbv-sub {
  margin: 6px 0 0;
  color: var(--wbv-text-2, #656c75);
  font-size: 12px;
  line-height: 1.5;
}
.wbv-sub strong {
  color: #8b5313;
  font-weight: 600;
}
.wbv-month-heading {
  display: flex;
  align-items: center;
  gap: 3px;
}
.wbv-month-heading h1 {
  margin: 0 7px;
}
.wbv-date-nav {
  display: flex;
  align-items: center;
  gap: 3px;
  padding-bottom: 3px;
}
.wbv-date-today {
  height: 24px;
  padding: 0 8px;
  border: 1px solid var(--wbv-line, #e7e5df);
  border-radius: 4px;
  background: var(--wbv-panel, #fff);
  color: var(--wbv-text-2, #656c75);
  font-size: 12px;
  cursor: pointer;
}
.wbv-date-today.active {
  color: var(--wbv-text-3, #9a9b96);
  cursor: default;
}
.wbv-date-today:not(:disabled):hover {
  border-color: #275ec4;
  color: #275ec4;
}
.wbv-month-nav {
  display: inline-grid;
  width: 24px;
  height: 24px;
  padding: 0;
  flex: 0 0 auto;
  place-items: center;
  border: 0;
  border-radius: 4px;
  background: transparent;
  color: var(--wbv-text-3, #9a9b96);
  cursor: pointer;
  transition: background 0.15s, color 0.15s;
}
.wbv-month-nav:hover {
  background: #eaeae5;
  color: var(--wbv-text, #252a31);
}
.wbv-month-nav:focus-visible,
.wbv-text-cta:focus-visible,
.wbv-retry:focus-visible,
.wbv-row-link:focus-visible,
.wbv-page-btn:focus-visible,
.wbv-subtab:focus-visible {
  outline: 2px solid var(--el-color-primary-light-5);
  outline-offset: 2px;
}
.wbv-text-cta {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 0;
  border: 0;
  background: transparent;
  color: #255fbf;
  font-size: 12px;
  white-space: nowrap;
  cursor: pointer;
}
.wbv-text-cta:hover {
  color: #1d4b9b;
}
.wbv-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 10px 14px;
  border: 1px solid #ead0d4;
  border-radius: 6px;
  background: #fff8f8;
  color: #a34454;
  font-size: 12px;
}
.wbv-error-inset {
  margin: 0 20px 16px;
}
.wbv-retry {
  padding: 2px 4px;
  border: 0;
  background: transparent;
  color: inherit;
  font: inherit;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
}
.wbv-retry:disabled {
  opacity: 0.55;
  cursor: default;
}
.wbv-today-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 300px;
  align-items: start;
  gap: 18px;
  min-width: 0;
}
.wbv-today-main,
.wbv-today-aside {
  min-width: 0;
}
.wbv-today-aside {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

/* 月度卡片 */
.wbv-card {
  min-width: 0;
  border: 1px solid var(--wbv-line, #e7e5df);
  border-radius: 8px;
  background: var(--wbv-panel, #fff);
  overflow: hidden;
}
.wbv-overview-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-height: 220px;
}
.wbv-summary-band {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  padding: 22px 24px;
}
.wbv-sum-cell {
  min-width: 0;
  padding-right: 24px;
}
.wbv-sum-cell + .wbv-sum-cell {
  padding-right: 0;
  padding-left: 28px;
  border-left: 1px solid var(--wbv-line-soft, #efede8);
}
.wbv-sum-label {
  color: var(--wbv-text-3, #9a9b96);
  font-size: 12px;
}
.wbv-sum-value {
  margin-top: 10px;
  color: var(--wbv-text, #252a31);
  font-size: 34px;
  font-weight: 650;
  font-variant-numeric: tabular-nums;
  letter-spacing: -0.02em;
  line-height: 1.15;
}
.wbv-sum-value span {
  margin-left: 5px;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0;
}
.wbv-sum-value.wbv-sum-money {
  font-size: 32px;
}
.wbv-sum-meta {
  margin: 10px 0 0;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  line-height: 1.5;
}
.wbv-sum-meta strong {
  color: var(--wbv-text-2, #656c75);
  font-weight: 600;
}
.wbv-history-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding: 18px 20px 14px;
}
.wbv-history-head h2 {
  margin: 0 0 4px;
  color: var(--wbv-text, #252a31);
  font-size: 15px;
  font-weight: 650;
}
.wbv-history-head p {
  margin: 0;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
}
.wbv-trend-period {
  padding-top: 2px;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  white-space: nowrap;
}
.wbv-history-table {
  width: 100%;
  border-collapse: collapse;
  table-layout: fixed;
}
.wbv-history-table th,
.wbv-history-table td {
  padding: 0 20px;
  text-align: left;
}
.wbv-history-table th {
  height: 36px;
  border-top: 1px solid var(--wbv-line-soft, #efede8);
  border-bottom: 1px solid var(--wbv-line-soft, #efede8);
  background: #fbfbf8;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  font-weight: 500;
}
.wbv-history-table td {
  padding-top: 10px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--wbv-line-soft, #efede8);
  color: var(--wbv-text-2, #656c75);
  font-size: 12px;
  vertical-align: middle;
}
.wbv-history-table tbody tr:last-child td {
  border-bottom: 0;
}
.wbv-history-table tbody tr.selected td {
  background: #f8faff;
}
.wbv-history-month strong {
  color: var(--wbv-text, #252a31);
  font-size: 12px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.wbv-history-month span {
  margin-left: 6px;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
}
.wbv-bar-cell {
  display: grid;
  grid-template-columns: minmax(66px, auto) minmax(0, 1fr);
  align-items: center;
  gap: 14px;
}
.wbv-bar-cell .num {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.wbv-inline-bar {
  display: block;
  height: 4px;
  border-radius: 4px;
  background: #ecebe6;
  overflow: hidden;
}
.wbv-inline-bar i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: #7898d8;
  transition: width 0.2s ease;
}
.wbv-inline-bar.is-money i {
  background: #b7a17a;
}
.wbv-trend-notes {
  display: flex;
  justify-content: space-between;
  gap: 20px;
  padding: 12px 20px 14px;
  border-top: 1px solid var(--wbv-line-soft, #efede8);
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  line-height: 1.5;
}
.wbv-table-empty {
  height: 140px;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 12px;
  text-align: center !important;
}

/* 月度明细 */
.wbv-detail-top {
  display: flex;
  align-items: stretch;
  justify-content: space-between;
  gap: 16px;
  padding: 0 20px;
  border-bottom: 1px solid var(--wbv-line-soft, #efede8);
}
.wbv-subtabs {
  display: flex;
  align-items: stretch;
  gap: 22px;
}
.wbv-subtab {
  position: relative;
  padding: 15px 2px 13px;
  border: 0;
  background: transparent;
  color: var(--wbv-text-2, #656c75);
  font-size: 13px;
  cursor: pointer;
  white-space: nowrap;
}
.wbv-subtab:hover {
  color: #255fbf;
}
.wbv-subtab.active {
  color: #255fbf;
  font-weight: 600;
}
.wbv-subtab.active::after {
  position: absolute;
  right: 0;
  bottom: -1px;
  left: 0;
  height: 2px;
  background: #255fbf;
  content: "";
}
.wbv-subcount {
  margin-left: 4px;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}
.wbv-subtab.active .wbv-subcount {
  color: #5d7fbe;
}
.wbv-detail-note {
  display: flex;
  align-items: center;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  white-space: nowrap;
}
.wbv-detail-panel {
  min-height: 280px;
}
.wbv-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  min-height: 58px;
  padding: 12px 20px;
}
.wbv-toolbar-left {
  display: flex;
  align-items: center;
  gap: 14px;
  min-width: 0;
}
.wbv-select {
  width: 144px;
}
.wbv-filter-note {
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  line-height: 1.5;
}
.wbv-pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 13px 20px;
  border-top: 1px solid var(--wbv-line-soft, #efede8);
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
}
.wbv-pager-btns {
  display: flex;
  align-items: center;
  gap: 6px;
  /* 浮动助手固定在视口右下；为末页按钮留出让位，避免被它挡住。 */
  margin-right: 68px;
}
.wbv-page-btn {
  display: inline-grid;
  width: 25px;
  height: 25px;
  padding: 0;
  place-items: center;
  border: 1px solid var(--wbv-line, #e7e5df);
  border-radius: 4px;
  background: #fff;
  color: var(--wbv-text-2, #656c75);
  cursor: pointer;
}
.wbv-page-btn:hover:not(:disabled) {
  border-color: var(--el-color-primary-light-5);
  color: #255fbf;
}
.wbv-page-btn:disabled {
  opacity: 0.4;
  cursor: default;
}
.wbv-page-current {
  display: inline-grid;
  width: 25px;
  height: 25px;
  place-items: center;
  border-radius: 4px;
  background: #eaf0fb;
  color: #255fbf;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

/* 收费明细 */
.wbv-bill-wrap {
  min-height: 190px;
  overflow-x: auto;
}
.wbv-bill-table {
  width: 100%;
  min-width: 700px;
  border-collapse: collapse;
  table-layout: fixed;
}
.wbv-bill-table th,
.wbv-bill-table td {
  padding: 0 20px;
  text-align: left;
}
.wbv-bill-table th {
  height: 38px;
  border-top: 1px solid var(--wbv-line-soft, #efede8);
  border-bottom: 1px solid var(--wbv-line-soft, #efede8);
  background: #fbfbf8;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  font-weight: 500;
}
.wbv-bill-table td {
  padding-top: 11px;
  padding-bottom: 11px;
  border-bottom: 1px solid var(--wbv-line-soft, #efede8);
  color: var(--wbv-text-2, #656c75);
  font-size: 12px;
}
.wbv-bill-table tbody tr:last-child td {
  border-bottom: 0;
}
.wbv-bill-table .align-right {
  text-align: right;
}
.wbv-bill-student {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.wbv-bill-avatar {
  display: inline-grid;
  width: 24px;
  height: 24px;
  flex: 0 0 auto;
  place-items: center;
  border-radius: 50%;
  background: #e9ebee;
  color: #68717d;
  font-size: 10px;
  font-weight: 600;
}
.wbv-bill-student strong {
  overflow: hidden;
  color: var(--wbv-text, #252a31);
  font-size: 12px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.wbv-bill-amount {
  color: var(--wbv-text, #252a31) !important;
  font-weight: 600;
}
.wbv-paid {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: #3f7a58;
  font-size: 12px;
  white-space: nowrap;
}
.wbv-paid i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: currentColor;
}
.wbv-row-link {
  padding: 2px 0;
  border: 0;
  background: transparent;
  color: #255fbf;
  font-size: 11px;
  cursor: pointer;
  white-space: nowrap;
}
.wbv-row-link:hover {
  color: #1d4b9b;
}
.wbv-bill-empty {
  display: flex;
  height: 190px;
  align-items: center;
  justify-content: center;
}
.wbv-attendance-wrap {
  min-width: 0;
}

/* 上月漏点抽屉 */
.wbv-missed-content {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-width: 0;
  color: var(--wbv-text, #252a31);
}
.wbv-missed-note {
  margin: 0;
  padding: 12px 14px;
  border: 1px solid var(--wbv-line, #e7e5df);
  border-radius: 6px;
  background: #f8f8f4;
  color: var(--wbv-text-2, #656c75);
  font-size: 12px;
  line-height: 1.6;
}
.wbv-drawer-pager {
  border: 1px solid var(--wbv-line, #e7e5df);
  border-radius: 6px;
  background: #fff;
}

@media (max-width: 1200px) {
  .wbv-today-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
@media (max-width: 860px) {
  .wbv-head {
    align-items: flex-start;
    flex-direction: column;
    gap: 12px;
  }
  .wbv-summary-band {
    grid-template-columns: minmax(0, 1fr);
    padding: 18px 20px;
  }
  .wbv-sum-cell {
    padding-right: 0;
  }
  .wbv-sum-cell + .wbv-sum-cell {
    margin-top: 18px;
    padding-top: 18px;
    padding-left: 0;
    border-top: 1px solid var(--wbv-line-soft, #efede8);
    border-left: 0;
  }
  .wbv-trend-notes {
    flex-direction: column;
    gap: 5px;
  }
  .wbv-detail-top {
    align-items: flex-start;
    flex-direction: column;
    gap: 0;
    padding-bottom: 10px;
  }
  .wbv-detail-note {
    padding-bottom: 4px;
  }
  .wbv-toolbar {
    align-items: flex-start;
    flex-direction: column;
    gap: 8px;
  }
  .wbv-subtabs {
    gap: 16px;
  }
}
</style>
