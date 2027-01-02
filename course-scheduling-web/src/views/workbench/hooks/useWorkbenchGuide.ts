import { nextTick, onBeforeUnmount, watch } from 'vue';
import type { Ref } from 'vue';
import { ElMessage } from 'element-plus';
import { getLesson } from '@/api/lesson';
import { getWorkbenchMissedLessons, getWorkbenchMonthLessons } from '@/api/workbench';
import { addMonths } from '@/utils/date';
import { dateQuery, positiveIdQuery, singleQueryValue, stripGuideQuery } from '@/utils/agent';
import type { DetailView } from './useWorkbenchView';
import type { WorkbenchModel } from './useWorkbenchModel';

const GUIDE_INVALID = '引导已失效，请在原页面重新办理';
const GUIDE_SCROLL_MAX_FRAMES = 20;
const GUIDE_API_MAX_PAGES = 100;
const GUIDE_API_PAGE_SIZE = 100;

type GuideDeps = {
  route: ReturnType<typeof import('vue-router').useRoute>;
  router: ReturnType<typeof import('vue-router').useRouter>;
  setView: (view: 'today' | 'overview' | DetailView | 'students') => Promise<void>;
  guidedLessonId: Ref<number | null>;
  model: Pick<WorkbenchModel,
    'overview' | 'selectedMonth' | 'monthSubjectId' | 'monthSize' | 'missedSize' |
    'missedDrawer' | 'todayLessons' | 'missedData' | 'missedLoading' | 'todayPanelRef' |
    'loadOverview' | 'loadMonthLessons' | 'loadMissedLessons' | 'setSelectedMonth'>;
};

/** 按 100 条/页扫描服务端列表，定位课次在前端分页中的页码 */
const findPageByLesson = async (
  fetcher: (page: number) => Promise<{ lessons: { lessonId: number }[]; total: number }>,
  lessonId: number,
  pageSize: number,
): Promise<number | null> => {
  let offset = 0;
  for (let apiPage = 1; apiPage <= GUIDE_API_MAX_PAGES; apiPage += 1) {
    const res = await fetcher(apiPage);
    const index = res.lessons.findIndex((l) => l.lessonId === lessonId);
    if (index >= 0) return Math.floor((offset + index) / pageSize) + 1;
    offset += res.lessons.length;
    if (res.lessons.length === 0 || offset >= res.total) break;
  }
  return null;
};

/** 表格/抽屉布局可能晚于单次 nextTick，等目标行有实际尺寸后再滚动一次 */
const scheduleScrollRetry = (
  row: HTMLElement,
  setRafId: (id: number | null) => void,
): void => {
  let frames = 0;
  const retryScroll = (): void => {
    setRafId(null);
    if (!row.isConnected) return;
    if (row.getBoundingClientRect().height > 0) {
      row.scrollIntoView?.({ behavior: 'smooth', block: 'center' });
      return;
    }
    if (++frames < GUIDE_SCROLL_MAX_FRAMES) setRafId(requestAnimationFrame(retryScroll));
  };
  setRafId(requestAnimationFrame(retryScroll));
};

/** 助手引导定位器：分页查找目标课次、滚动高亮并分发到对应视图 */
const useWorkbenchGuideLocators = (deps: GuideDeps) => {
  const { setView, guidedLessonId, model } = deps;
  let guideScrollRafId: number | null = null;

  const cancelGuideScrollRetry = (): void => {
    if (guideScrollRafId !== null) {
      cancelAnimationFrame(guideScrollRafId);
      guideScrollRafId = null;
    }
  };
  onBeforeUnmount(cancelGuideScrollRetry);

  const findMonthPageForLesson = (lessonId: number): Promise<number | null> =>
    findPageByLesson(
      (apiPage) =>
        getWorkbenchMonthLessons({
          month: model.selectedMonth.value,
          subjectId: model.monthSubjectId.value || undefined,
          includeDead: false,
          page: apiPage,
          size: GUIDE_API_PAGE_SIZE,
        }),
      lessonId,
      model.monthSize.value,
    );

  const findMissedPageForLesson = (lessonId: number, month: string): Promise<number | null> =>
    findPageByLesson(
      (apiPage) => getWorkbenchMissedLessons({ month, page: apiPage, size: GUIDE_API_PAGE_SIZE }),
      lessonId,
      model.missedSize.value,
    );

  const scrollToGuided = async (
    lessonId: number,
    where: 'today' | 'month' | 'missed',
  ): Promise<void> => {
    await nextTick();
    const selector =
      where === 'today'
        ? `.agent-guided-lesson[data-lesson-id="${lessonId}"]`
        : where === 'missed'
          ? '.wbv-missed-content .agent-guided-lesson'
          : '.agent-guided-lesson';
    const root = where === 'today' ? model.todayPanelRef.value : document;
    const row = root?.querySelector(selector) as HTMLElement | null;
    row?.scrollIntoView?.({ behavior: 'smooth', block: 'center' });
    // 表格/抽屉布局可能晚于单次 nextTick，等目标行有实际尺寸后再滚动一次。
    cancelGuideScrollRetry();
    if (row) scheduleScrollRetry(row, (id) => { guideScrollRafId = id; });
  };

  const guideToToday = async (lessonId: number): Promise<void> => {
    guidedLessonId.value = lessonId;
    await setView('today');
    await scrollToGuided(lessonId, 'today');
  };

  const guideToMonth = async (lessonId: number, targetMonth: string): Promise<void> => {
    model.monthSubjectId.value = 0;
    model.setSelectedMonth(targetMonth);
    await setView('detail-course');
    const page = await findMonthPageForLesson(lessonId);
    if (page === null) {
      ElMessage.info('该课次不在当前课程明细列表中，请切换到对应日期/列表后，按页面原有按钮办理');
      return;
    }
    guidedLessonId.value = lessonId;
    await model.loadMonthLessons(page);
    await scrollToGuided(lessonId, 'month');
  };

  const guideToMissed = async (lessonId: number, targetMonth: string): Promise<void> => {
    await setView('today');
    model.missedDrawer.value = true;
    const page = await findMissedPageForLesson(lessonId, targetMonth);
    if (page === null) {
      ElMessage.info('该课次不在上月漏点列表中，请按页面原有入口继续办理');
      return;
    }
    guidedLessonId.value = lessonId;
    await model.loadMissedLessons(page);
    await scrollToGuided(lessonId, 'missed');
  };

  return {
    scrollToGuided, findMonthPageForLesson, findMissedPageForLesson,
    guideToToday, guideToMonth, guideToMissed,
  };
};

/** 助手引导 intent（§10.6.2）：解析 query 并分发到今日 / 本月明细 / 上月漏点 */
const useWorkbenchGuideIntent = (deps: GuideDeps & {
  locators: ReturnType<typeof useWorkbenchGuideLocators>;
}) => {
  const { route, router, model, locators } = deps;
  const { guideToToday, guideToMonth, guideToMissed } = locators;
  let guideFullPath = '';
  let guideRunning = false;
  const clearGuideQuery = async (): Promise<void> => {
    if (route.query.intent === undefined) return;
    const rest = stripGuideQuery(route.query as Record<string, unknown>, [
      'intent',
      'lessonId',
      'date',
    ]);
    await router.replace({ path: route.path, query: rest });
  };

  const ensureWorkbenchDataLoaded = async (): Promise<void> => {
    if (!model.overview.value) await model.loadOverview();
  };

const handleGuideIntent = async (): Promise<void> => {
    const intent = singleQueryValue(route.query.intent);
    if (!intent) {
      guideFullPath = '';
      return;
    }
    if (intent !== 'daily') return;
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
      const targetMonth = (detail.lessonDate ?? date ?? '').slice(0, 7);
      const monthNow = model.overview.value?.month ?? '';
      if (model.todayLessons.value.some((l) => l.lessonId === lessonId)) {
        await guideToToday(lessonId);
        return;
      }
      if (targetMonth && targetMonth === monthNow) {
        await guideToMonth(lessonId, targetMonth);
        return;
      }
      if (targetMonth && monthNow && targetMonth === addMonths(monthNow, -1)) {
        await guideToMissed(lessonId, targetMonth);
        return;
      }
      ElMessage.info('该课次不在当前日期或列表中，请切换到对应日期/列表后，按页面原有按钮办理');
    } finally {
      guideRunning = false;
      await clearGuideQuery();
    }
  };

  watch(
    () => route.query,
    () => {
      if (singleQueryValue(route.query.view) === 'missed') {
        model.missedDrawer.value = true;
      }
      void handleGuideIntent();
    },
    { immediate: true },
  );
};

/** 助手引导入口：组合定位器与 intent 分发 */
export const useWorkbenchGuide = (deps: GuideDeps): void => {
  const locators = useWorkbenchGuideLocators(deps);
  useWorkbenchGuideIntent({ ...deps, locators });
};
