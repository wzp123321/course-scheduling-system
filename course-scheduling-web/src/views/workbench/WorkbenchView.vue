<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Calendar, DataAnalysis, Tickets } from '@element-plus/icons-vue'
import { transferRefundPending } from '@/api/billing'
import { ApiError } from '@/api/error'
import { cleanParams } from '@/api/request'
import { getLesson } from '@/api/lesson'
import { getWorkbenchMissedLessons, getWorkbenchMonthLessons, getWorkbenchOverview } from '@/api/workbench'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import CompleteLessonDialog from '@/components/lesson/CompleteLessonDialog.vue'
import LeaveLessonDialog from '@/components/lesson/LeaveLessonDialog.vue'
import PartialLessonDialog from '@/components/lesson/PartialLessonDialog.vue'
import { useAuthStore } from '@/stores/auth'
import { useSubjectsStore } from '@/stores/subjects'
import { useAgentContextStore } from '@/stores/agentContext'
import type { RefundPendingVO } from '@/types/billing'
import type { OpConfirmPayload } from '@/types/common'
import type { LessonActionTarget } from '@/types/lesson'
import type {
  WorkbenchLessonVO,
  WorkbenchMissedLessonsVO,
  WorkbenchMonthLessonsVO,
  WorkbenchOverviewVO,
} from '@/types/workbench'
import { monthLabel, shortDate, weekdayLabel } from '@/utils/date'
import { dateQuery, monthQuery, positiveIdQuery, singleQueryValue, stripGuideQuery } from '@/utils/agent'
import { formatYuan } from '@/utils/money'
import MissedLessonsPanel from './components/MissedLessonsPanel.vue'
import MonthLessonsPanel from './components/MonthLessonsPanel.vue'
import TodayLessonsPanel from './components/TodayLessonsPanel.vue'
import TodoPanel from './components/TodoPanel.vue'
import { findLessonPage, toActionTarget } from './workbenchLogic'

/**
 * 教师场景工作台：固定一屏外壳 + 分区内滚 + 月度列表后端分页。
 * 全部数据来自 workbench 接口；operable 一律以服务端响应为准。
 */
const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const subjectsStore = useSubjectsStore()
const agentContext = useAgentContextStore()
const CONTEXT_OWNER = 'workbench-home'
const PAGE_SIZE = 20

const overview = ref<WorkbenchOverviewVO | null>(null)
const overviewLoading = ref(true)
const overviewError = ref(false)
const monthData = ref<WorkbenchMonthLessonsVO | null>(null)
const monthLoading = ref(false)
const monthError = ref(false)
const monthPage = ref(1)
const pageSize = ref(PAGE_SIZE)
const missedData = ref<WorkbenchMissedLessonsVO | null>(null)
const missedLoading = ref(false)
const missedError = ref(false)
const missedPage = ref(1)
const monthSubjectId = ref(0)
const activeTab = ref<'month' | 'missed'>('month')
const tabsPanelRef = ref<HTMLElement | null>(null)
const todayPanelRef = ref<HTMLElement | null>(null)

const completeState = reactive<{ visible: boolean; target: LessonActionTarget | null }>({
  visible: false,
  target: null,
})
const partialState = reactive<{ visible: boolean; target: LessonActionTarget | null }>({
  visible: false,
  target: null,
})
const leaveState = reactive<{ visible: boolean; target: LessonActionTarget | null }>({
  visible: false,
  target: null,
})
const transferState = reactive<{ visible: boolean; todo: RefundPendingVO | null; loading: boolean }>({
  visible: false,
  todo: null,
  loading: false,
})

const stats = computed(() => overview.value?.stats ?? null)
const todayLessons = computed(() => overview.value?.todayLessons ?? [])
const pendingCount = computed<string | number>(() => stats.value?.monthPendingCount ?? '—')
const todoCount = computed<string | number>(() => stats.value?.todoCount ?? '—')
const todoCountNumber = computed(() => Number(todoCount.value) || 0)
const missedCount = computed(() => stats.value?.missedCount ?? 0)
const todayDone = computed(
  () => todayLessons.value.filter((l) => l.status === 'COMPLETED' || l.status === 'PARTIAL').length,
)
const todayProgress = computed(() =>
  todayLessons.value.length ? Math.round((todayDone.value / todayLessons.value.length) * 100) : 0,
)

const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 12) return '上午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})
const heroDate = computed(() => {
  const date = overview.value?.date
  return date ? `${shortDate(date)} ${weekdayLabel(date)}` : '今天'
})
const heroSub = computed(() => {
  const total = todayLessons.value.length
  const pending = Number(pendingCount.value) || 0
  if (!total) return `今天没有排课${pending ? `，本月还有 ${pending} 节待补点` : '，可以安排下一阶段课程'}`
  return `今天 ${total} 节课，已点 ${todayDone.value} 节${pending ? ` · 本月 ${pending} 节待补点` : ''}`
})
const missedTabLabel = computed(() => `上月漏点（${missedCount.value}）`)
const transferHint = computed(() => {
  const t = transferState.todo
  if (!t) return ''
  return `${t.studentName} · ${t.subjectName} · ${monthLabel(t.sourceMonth)} 折价 ${formatYuan(t.amount)}`
})

/** 本月节奏：直接使用后端按整月统计的 5 个周桶，不受翻页影响 */
const rhythmBars = computed(() =>
  (monthData.value?.weeklyCounts ?? [0, 0, 0, 0, 0]).map((count, i) => ({ label: `${i + 1}周`, count })),
)

async function loadOverview(): Promise<void> {
  overviewLoading.value = true
  try {
    overview.value = await getWorkbenchOverview()
    overviewError.value = false
  } catch {
    // 错误提示由请求层统一弹出；标记失败态以展示重试入口
    overviewError.value = true
  } finally {
    overviewLoading.value = false
  }
}

async function loadMonthLessons(page = monthPage.value): Promise<void> {
  monthLoading.value = true
  monthError.value = false
  try {
    const data = await getWorkbenchMonthLessons(cleanParams({
      month: overview.value?.month,
      subjectId: monthSubjectId.value || undefined,
      includeDead: false,
      page,
      size: pageSize.value,
    }))
    const maxPage = Math.max(1, Math.ceil(data.total / pageSize.value))
    if (page > maxPage) {
      monthPage.value = maxPage
      await loadMonthLessons(maxPage)
      return
    }
    monthPage.value = page
    monthData.value = data
  } catch {
    monthError.value = true
  } finally {
    monthLoading.value = false
  }
}

async function loadMissedLessons(page = missedPage.value): Promise<void> {
  missedLoading.value = true
  missedError.value = false
  try {
    const data = await getWorkbenchMissedLessons(cleanParams({ page, size: pageSize.value }))
    const maxPage = Math.max(1, Math.ceil(data.total / pageSize.value))
    if (page > maxPage) {
      missedPage.value = maxPage
      await loadMissedLessons(maxPage)
      return
    }
    missedPage.value = page
    missedData.value = data
  } catch {
    missedError.value = true
  } finally {
    missedLoading.value = false
  }
}

async function refreshAll(): Promise<void> {
  // 先刷新 overview，避免 loadMonthLessons 读取到跨月前的旧 month
  await loadOverview()
  await Promise.allSettled([loadMonthLessons(), loadMissedLessons()])
}

function openComplete(l: WorkbenchLessonVO): void {
  completeState.target = toActionTarget(l)
  completeState.visible = true
}

function openPartial(l: WorkbenchLessonVO): void {
  partialState.target = toActionTarget(l)
  partialState.visible = true
}

function openLeave(l: WorkbenchLessonVO): void {
  leaveState.target = toActionTarget(l)
  leaveState.visible = true
}

function openTransfer(todo: RefundPendingVO): void {
  transferState.todo = todo
  transferState.visible = true
}

async function onActionChanged(): Promise<void> {
  await refreshAll()
}

async function onSubjectChange(id: number | string): Promise<void> {
  monthSubjectId.value = Number(id)
  monthPage.value = 1
  await loadMonthLessons(1)
}

async function onMonthPageChange(page: number): Promise<void> {
  await loadMonthLessons(page)
}

async function onMissedPageChange(page: number): Promise<void> {
  await loadMissedLessons(page)
}

async function onPageSizeChange(size: number): Promise<void> {
  pageSize.value = size
  monthPage.value = 1
  missedPage.value = 1
  await Promise.allSettled([loadMonthLessons(1), loadMissedLessons(1)])
}

function goMissed(): void {
  activeTab.value = 'missed'
}

async function scrollToToday(): Promise<void> {
  await nextTick()
  const body = todayPanelRef.value?.querySelector('.timeline-body') as HTMLElement | null
  body?.scrollTo({ top: 0, behavior: 'smooth' })
}

async function onTransferConfirm(payload: OpConfirmPayload): Promise<void> {
  const todo = transferState.todo
  if (!todo || transferState.loading) return
  transferState.loading = true
  try {
    await transferRefundPending(todo.id, { remark: payload.remark, attachmentIds: payload.attachmentIds })
    ElMessage.success(`已标记转账：${todo.studentName} ${formatYuan(todo.amount)}`)
    transferState.visible = false
    await refreshAll()
  } catch (err) {
    if (err instanceof ApiError && err.code === 42205) {
      transferState.visible = false
      await refreshAll()
    }
  } finally {
    transferState.loading = false
  }
}

onMounted(async () => {
  await subjectsStore.loadEnabled()
  await loadOverview()
  await Promise.all([loadMonthLessons(1), loadMissedLessons(1)])
})

// ------------------------------ 助手：页面上下文登记（§10.6.1） ------------------------------
const guidedLessonId = ref<number | null>(null)

const contextLessonId = computed<number | null>(() => {
  if (completeState.visible && completeState.target) return completeState.target.lessonId
  if (partialState.visible && partialState.target) return partialState.target.lessonId
  if (leaveState.visible && leaveState.target) return leaveState.target.lessonId
  return guidedLessonId.value
})

watch(
  [() => overview.value?.date, () => overview.value?.month, contextLessonId],
  () => {
    agentContext.setPageContext(CONTEXT_OWNER, {
      routeName: 'workbench-home',
      date: dateQuery(overview.value?.date) ?? undefined,
      month: monthQuery(overview.value?.month) ?? undefined,
      lessonId: contextLessonId.value ?? undefined,
    })
  },
  { immediate: true },
)
onBeforeUnmount(() => agentContext.clearPageContext(CONTEXT_OWNER))

// ------------------------------ 助手：引导 intent（§10.6.2） ------------------------------
const GUIDE_INVALID = '引导已失效，请在原页面重新办理'
let guideFullPath = ''
let guideRunning = false

async function clearGuideQuery(): Promise<void> {
  if (route.query.intent === undefined) return
  const rest = stripGuideQuery(route.query as Record<string, unknown>, ['intent', 'lessonId', 'date'])
  await router.replace({ path: route.path, query: rest })
}

async function ensureWorkbenchDataLoaded(): Promise<void> {
  if (!overview.value) await loadOverview()
  await Promise.all([loadMonthLessons(monthPage.value), loadMissedLessons(missedPage.value)])
}

async function highlightGuidedLesson(lessonId: number): Promise<void> {
  await nextTick()
  const sel = `.agent-guided-lesson[data-lesson-id="${lessonId}"]`
  const row =
    (todayPanelRef.value?.querySelector(sel) as HTMLElement | null) ??
    (tabsPanelRef.value?.querySelector(sel) as HTMLElement | null) ??
    (document.querySelector(sel) as HTMLElement | null)
  row?.scrollIntoView?.({ behavior: 'smooth', block: 'center' })
}

async function handleGuideIntent(): Promise<void> {
  const intent = singleQueryValue(route.query.intent)
  if (!intent) {
    guideFullPath = ''
    return
  }
  if (intent !== 'daily') return
  const key = route.fullPath
  if (guideRunning || key === guideFullPath) return
  guideFullPath = key
  guideRunning = true
  try {
    const lessonId = positiveIdQuery(singleQueryValue(route.query.lessonId))
    const rawDate = singleQueryValue(route.query.date)
    const date = rawDate === null ? null : dateQuery(rawDate)
    if (lessonId === null || (rawDate !== null && date === null)) {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    let detail: Awaited<ReturnType<typeof getLesson>>
    try {
      detail = await getLesson(lessonId)
    } catch {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    if (date !== null && detail.lessonDate && detail.lessonDate !== date) {
      ElMessage.warning(GUIDE_INVALID)
      return
    }
    await ensureWorkbenchDataLoaded()
    if (todayLessons.value.some((l) => l.lessonId === lessonId)) {
      guidedLessonId.value = lessonId
      await highlightGuidedLesson(lessonId)
      return
    }
    const missedGuidePage = await findLessonPage(lessonId, (page) =>
      getWorkbenchMissedLessons({ page, size: 100 }))
    if (missedGuidePage !== null) {
      activeTab.value = 'missed'
      missedPage.value = missedGuidePage
      await loadMissedLessons(missedGuidePage)
      guidedLessonId.value = lessonId
      await highlightGuidedLesson(lessonId)
      return
    }
    const monthGuidePage = await findLessonPage(lessonId, (page) =>
      getWorkbenchMonthLessons(cleanParams({
        month: overview.value?.month,
        includeDead: false,
        page,
        size: 100,
      })))
    if (monthGuidePage !== null) {
      activeTab.value = 'month'
      monthSubjectId.value = 0
      monthPage.value = monthGuidePage
      await loadMonthLessons(monthGuidePage)
      guidedLessonId.value = lessonId
      await highlightGuidedLesson(lessonId)
      return
    }
    ElMessage.info('该课次不在当前日期或列表中，请切换到对应日期/列表后，按页面原有按钮办理')
  } finally {
    guideRunning = false
    await clearGuideQuery()
  }
}

watch(
  () => route.query,
  () => {
    void handleGuideIntent()
  },
  { immediate: true },
)
</script>

<template>
  <div class="wb-page">
    <!-- 工作台指标区 -->
    <section class="wb-metrics">
      <el-card shadow="never" class="wb-metric-card">
        <div class="wb-metric-head">
          <div>
            <h1 class="wb-greeting">{{ greeting }}，{{ auth.displayName || '老师' }}</h1>
            <p v-if="!overviewError" class="wb-greeting-sub">{{ heroDate }} · {{ heroSub }}</p>
          </div>
          <div class="wb-metric-actions">
            <el-button type="primary" :icon="Tickets" @click="scrollToToday">处理今日课程</el-button>
            <el-button :icon="Calendar" @click="router.push('/admin/schedule')">排课</el-button>
            <el-button :icon="DataAnalysis" @click="goMissed">{{ missedTabLabel }}</el-button>
          </div>
        </div>

        <div v-if="overviewError" class="wb-metric-error">
          <span>工作台数据加载失败，今日进度与待办暂不可用</span>
          <el-button text type="primary" :loading="overviewLoading" @click="loadOverview">重试</el-button>
        </div>
        <div v-else class="wb-metric-row" v-loading="overviewLoading">
          <el-statistic title="今日已点 / 总数" :value="todayDone" :suffix="`/ ${todayLessons.length}`" />
          <el-statistic title="待办" :value="todoCountNumber" suffix="笔" />
          <div class="wb-metric-progress">
            <span class="wb-metric-label">今日进度</span>
            <el-progress :percentage="todayProgress" :stroke-width="8" :show-text="false" />
            <span class="wb-metric-value num">{{ todayProgress }}%</span>
          </div>
        </div>
      </el-card>
    </section>

    <!-- 今日课表时间轴 + 待办聚焦 -->
    <div ref="todayPanelRef" class="wb-grid wb-main-grid">
      <TodayLessonsPanel
        :lessons="todayLessons"
        :date="overview?.date"
        :loading="overviewLoading"
        :guided-lesson-id="guidedLessonId"
        @complete="openComplete"
        @partial="openPartial"
        @leave="openLeave"
      />
      <div class="wb-side-stack">
        <TodoPanel
          :todos="overview?.todos ?? []"
          :loading="overviewLoading"
          @transfer="openTransfer"
        />
      </div>
    </div>

    <!-- 本月排课 / 上月漏点 + 本月节奏 -->
    <section ref="tabsPanelRef" class="wb-lower">
      <div class="lower-head">
        <div class="lower-tabs" role="tablist">
          <button
            type="button"
            role="tab"
            :aria-selected="activeTab === 'month'"
            :class="{ active: activeTab === 'month' }"
            @click="activeTab = 'month'"
          >
            本月排课 <span class="tab-badge num">{{ monthData?.total ?? 0 }}</span>
          </button>
          <button
            type="button"
            role="tab"
            :aria-selected="activeTab === 'missed'"
            :class="{ active: activeTab === 'missed' }"
            @click="activeTab = 'missed'"
          >
            {{ missedTabLabel }}
          </button>
        </div>
        <div class="lower-tools">
          <el-radio-group
            v-if="activeTab === 'month'"
            :model-value="monthSubjectId"
            class="subject-switch"
            @update:model-value="onSubjectChange"
          >
            <el-radio-button :value="0">全部学科</el-radio-button>
            <el-radio-button v-for="s in subjectsStore.enabled" :key="s.id" :value="s.id">{{ s.name }}</el-radio-button>
          </el-radio-group>
          <div class="rhythm" title="本月各周课次数">
            <span class="rhythm-label">本月节奏 · {{ monthLabel(monthData?.month) }}</span>
            <div class="rhythm-bars">
              <div v-for="bar in rhythmBars" :key="bar.label" class="rhythm-col" :title="`${bar.label}：${bar.count} 节`">
                <span
                  class="rhythm-bar"
                  :style="{ height: Math.max(4, (bar.count / Math.max(1, ...rhythmBars.map((b) => b.count))) * 100) + '%' }"
                />
                <small>{{ bar.label }}</small>
              </div>
            </div>
          </div>
        </div>
      </div>

      <template v-if="activeTab === 'month'">
        <div v-if="monthError" class="lower-error">
          <span>本月排课加载失败，请重试</span>
          <el-button text type="primary" :loading="monthLoading" @click="loadMonthLessons()">重试</el-button>
        </div>
        <template v-else>
          <div v-loading="monthLoading" class="table-scroll">
            <MonthLessonsPanel
              :data="monthData"
              :loading="monthLoading"
              :guided-lesson-id="guidedLessonId"
              @complete="openComplete"
              @partial="openPartial"
              @leave="openLeave"
            />
          </div>
          <div class="panel-foot between">
            <span class="foot-tip num">共 {{ monthData?.total ?? 0 }} 节</span>
            <el-pagination
              background
              layout="total, sizes, prev, pager, next"
              :total="monthData?.total ?? 0"
              :page-sizes="[10, 20, 50]"
              v-model:current-page="monthPage"
              v-model:page-size="pageSize"
              @current-change="onMonthPageChange"
              @size-change="onPageSizeChange"
            />
          </div>
        </template>
      </template>

      <template v-else>
        <div v-if="missedError" class="lower-error">
          <span>上月漏点加载失败，请重试</span>
          <el-button text type="primary" :loading="missedLoading" @click="loadMissedLessons()">重试</el-button>
        </div>
        <template v-else>
          <div v-loading="missedLoading" class="table-scroll">
            <MissedLessonsPanel
              :data="missedData"
              :loading="missedLoading"
              :guided-lesson-id="guidedLessonId"
              @complete="openComplete"
              @partial="openPartial"
              @leave="openLeave"
            />
          </div>
          <div class="panel-foot between">
            <span class="foot-tip num">共 {{ missedData?.total ?? 0 }} 节</span>
            <el-pagination
              background
              layout="total, sizes, prev, pager, next"
              :total="missedData?.total ?? 0"
              :page-sizes="[10, 20, 50]"
              v-model:current-page="missedPage"
              v-model:page-size="pageSize"
              @current-change="onMissedPageChange"
              @size-change="onPageSizeChange"
            />
          </div>
        </template>
      </template>
    </section>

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
  </div>
</template>

<style scoped>
.wb-page {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
  overflow: hidden;
}
.wb-metrics {
  flex-shrink: 0;
}
.wb-main-grid {
  display: flex;
  gap: 12px;
  margin-top: 0;
  flex: 0 1 auto;
  min-height: 160px;
  max-height: 38%;
  overflow: hidden;
}
.wb-main-grid > :first-child {
  flex: 1 1 0;
  min-width: 0;
  min-height: 0;
}
@media (max-width: 1100px) {
  .wb-page {
    flex: 0 0 auto;
    height: auto;
    overflow: visible;
  }
  .wb-main-grid {
    flex: 0 0 auto;
    flex-direction: column;
    align-items: stretch;
    max-height: none;
    min-height: 0;
    overflow: visible;
  }
  .wb-main-grid > :first-child,
  .wb-side-stack {
    flex: 0 0 auto;
    height: auto;
  }
  .wb-side-stack > * {
    flex: 0 0 auto;
  }
  .wb-main-grid :deep(.timeline-card),
  .wb-main-grid :deep(.todo-card),
  .wb-main-grid :deep(.timeline-body),
  .wb-main-grid :deep(.todo-body) {
    height: auto;
    flex: 0 0 auto;
    overflow: visible;
  }
  .wb-lower {
    flex: 0 0 auto;
    height: 400px;
  }
}
.wb-lower {
  flex: 1 1 0;
  min-height: 300px;
  display: flex;
  flex-direction: column;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
  overflow: hidden;
}

/* 工作台指标区：卡片 + 指标行 + 进度条 */
.wb-metric-card {
  --el-card-padding: 12px;
}
.wb-metric-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.wb-greeting {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--el-text-color-primary);
}
.wb-greeting-sub {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.wb-metric-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.wb-metric-actions .el-button + .el-button {
  margin-left: 0;
}
.wb-metric-row {
  display: flex;
  align-items: center;
  gap: 32px;
  margin-top: 12px;
  flex-wrap: wrap;
}
.wb-metric-progress {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 160px;
  flex: 1;
}
.wb-metric-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.wb-metric-value {
  font-size: 13px;
  font-weight: 500;
  color: var(--el-text-color-primary);
}
.wb-metric-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 12px;
  font-size: 13px;
  color: var(--el-color-danger);
}

.wb-side-stack {
  display: flex;
  flex-direction: column;
  min-height: 0;
  height: 100%;
}
.wb-side-stack > * {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.lower-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  padding: 12px 16px;
  border-bottom: 1px solid var(--el-border-color-light);
  flex-wrap: wrap;
  flex-shrink: 0;
}
.lower-tabs {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  background: var(--el-fill-color);
  padding: 3px;
  border-radius: 6px;
}
.lower-tabs button {
  border: none;
  background: transparent;
  padding: 0 14px;
  height: 30px;
  border-radius: 4px;
  color: var(--el-text-color-regular);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background 0.15s, color 0.15s;
}
.lower-tabs button.active {
  background: var(--el-bg-color);
  color: var(--el-color-primary);
  box-shadow: var(--el-box-shadow-lighter);
}
.tab-badge {
  margin-left: 6px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
  font-weight: 400;
}
.lower-tools {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.rhythm {
  display: flex;
  align-items: flex-end;
  gap: 12px;
}
.rhythm-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  padding-bottom: 2px;
}
.rhythm-bars {
  display: flex;
  align-items: flex-end;
  gap: 6px;
  height: 38px;
}
.rhythm-col {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: flex-end;
  gap: 2px;
  height: 100%;
}
.rhythm-bar {
  display: block;
  width: 12px;
  min-height: 4px;
  border-radius: 2px 2px 0 0;
  background: var(--el-color-primary-light-3);
  transition: height 0.3s ease;
}
.rhythm-col small {
  font-size: 10px;
  color: var(--el-text-color-placeholder);
}
.lower-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 16px;
  font-size: 13px;
  color: var(--el-color-danger);
}
.foot-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
