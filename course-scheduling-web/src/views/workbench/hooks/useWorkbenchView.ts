import { computed, onBeforeUnmount, ref, watch } from 'vue';
import type { Ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { useAgentContextStore } from '@/stores/agentContext';
import type { WorkbenchOverviewVO } from '@/types/workbench';
import type { LessonActionTarget } from '@/types/lesson';
import { dateQuery, monthQuery, singleQueryValue, stripGuideQuery } from '@/utils/agent';

export type TopView = 'cockpit' | 'today' | 'overview' | 'detail' | 'students';
export type DetailTab = 'course' | 'bill' | 'attendance';
export type DetailView = 'detail-course' | 'detail-bill' | 'detail-attendance';

/** 工作台视图路由与助手页面上下文登记（§10.6.1） */
export const useWorkbenchView = () => {
  const router = useRouter();
  const route = useRoute();
  const agentContext = useAgentContextStore();
  const CONTEXT_OWNER = 'workbench-home';

  const rawView = computed(() => singleQueryValue(route.query.view) ?? 'cockpit');
  const activeView = computed<TopView>(() => {
    if (rawView.value === 'overview' || rawView.value === 'students') {
      return rawView.value;
    }
    if (rawView.value === 'cockpit') return 'cockpit';
    if (rawView.value.startsWith('detail')) return 'detail';
    return 'today';
  });
  const detailTab = computed<DetailTab>(() => {
    if (rawView.value === 'detail-bill') return 'bill';
    if (rawView.value === 'detail-attendance') return 'attendance';
    return 'course';
  });

  const setView = async (view: 'today' | 'overview' | DetailView | 'students'): Promise<void> => {
    // 切换视图时移除助手引导参数，避免引导在本页被路由变化重复执行。
    const rest = stripGuideQuery(route.query as Record<string, unknown>, [
      'intent',
      'lessonId',
      'date',
    ]);
    rest.view = view;
    await router.replace({ path: '/workbench', query: rest });
  };

  const guidedLessonId = ref<number | null>(null);

  return { router, route, rawView, activeView, detailTab, setView, guidedLessonId, agentContext, CONTEXT_OWNER };
};

/** 将当前打开的办理动作与引导课次登记到助手上下文 */
type ActionState = { visible: boolean; target: LessonActionTarget | null };

export const registerWorkbenchPageContext = (deps: {
  agentContext: ReturnType<typeof useAgentContextStore>;
  CONTEXT_OWNER: string;
  overview: Ref<WorkbenchOverviewVO | null>;
  guidedLessonId: Ref<number | null>;
  completeState: ActionState;
  partialState: ActionState;
  leaveState: ActionState;
}): void => {
  const { agentContext, CONTEXT_OWNER, overview, guidedLessonId,
    completeState, partialState, leaveState } = deps;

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
        routeName: 'workbench-home',
        date: dateQuery(overview.value?.date) ?? undefined,
        month: monthQuery(overview.value?.month) ?? undefined,
        lessonId: contextLessonId.value ?? undefined,
      });
    },
    { immediate: true },
  );
  onBeforeUnmount(() => agentContext.clearPageContext(CONTEXT_OWNER));
};
