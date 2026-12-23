<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowRight, Calendar, Collection, DataAnalysis, Tickets } from '@element-plus/icons-vue'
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
import { toActionTarget } from './workbenchLogic'

/**
 * 教师场景工作台：问候与今日进度 Hero + 今日课表时间轴 + 待办聚焦 + 本月排课/漏点切换。
 * 全部数据来自 workbench 接口；operable 一律以服务端响应为准。
 */
const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const subjectsStore = useSubjectsStore()
const agentContext = useAgentContextStore()
const CONTEXT_OWNER = 'workbench-home'

const overview = ref<WorkbenchOverviewVO | null>(null)
const overviewLoading = ref(false)
const monthData = ref<WorkbenchMonthLessonsVO | null>(null)
const monthLoading = ref(false)
const missedData = ref<WorkbenchMissedLessonsVO | null>(null)
const missedLoading = ref(false)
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
const missedCount = computed(() => stats.value?.missedCount ?? 0)
const todayDone = computed(
  () => todayLessons.value.filter((l) => l.status === 'COMPLETED' || l.status === 'PARTIAL').length,
)
const todayProgress = computed(() =>
  todayLessons.value.length ? Math.round((todayDone.value / todayLessons.value.length) * 100) : 0,
)
/** 圆环周长 2πr（r=38） */
const RING_LENGTH = 2 * Math.PI * 38
const ringOffset = computed(() => RING_LENGTH * (1 - todayProgress.value / 100))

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
const missedTabLabel = computed(() => `上月漏点（${missedData.value?.total ?? 0}）`)
const transferHint = computed(() => {
  const t = transferState.todo
  if (!t) return ''
  return `${t.studentName} · ${t.subjectName} · ${monthLabel(t.sourceMonth)} 折价 ${formatYuan(t.amount)}`
})

/** 本月节奏：按自然周分桶统计课次数，用于工作台底部迷你柱状图 */
const rhythmBars = computed(() => {
  const buckets = [0, 0, 0, 0, 0, 0]
  for (const l of monthData.value?.lessons ?? []) {
    const day = Number(l.lessonDate?.slice(8, 10))
    if (!day) continue
    const idx = Math.min(Math.ceil(day / 7) - 1, buckets.length - 1)
    buckets[idx] += 1
  }
  const max = Math.max(1, ...buckets)
  return buckets.map((count, i) => ({ label: `${i + 1}周`, count, pct: Math.round((count / max) * 100) }))
})

async function loadOverview(): Promise<void> {
  overviewLoading.value = true
  try {
    overview.value = await getWorkbenchOverview()
  } catch {
    // 错误提示由请求层统一弹出；保留空态可重试
  } finally {
    overviewLoading.value = false
  }
}

async function loadMonthLessons(): Promise<void> {
  monthLoading.value = true
  try {
    monthData.value = await getWorkbenchMonthLessons(
      cleanParams({
        month: overview.value?.month,
        subjectId: monthSubjectId.value || undefined,
        includeDead: false,
      }),
    )
  } catch {
    // 保留上次数据 / 空态
  } finally {
    monthLoading.value = false
  }
}

async function loadMissedLessons(): Promise<void> {
  missedLoading.value = true
  try {
    missedData.value = await getWorkbenchMissedLessons()
  } catch {
    // 保留上次数据 / 空态
  } finally {
    missedLoading.value = false
  }
}

async function refreshAll(): Promise<void> {
  await Promise.allSettled([loadOverview(), loadMonthLessons(), loadMissedLessons()])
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

async function onSubjectChange(id: number): Promise<void> {
  monthSubjectId.value = id
  await loadMonthLessons()
}

async function goMissed(): Promise<void> {
  activeTab.value = 'missed'
  await nextTick()
  tabsPanelRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

async function scrollToToday(): Promise<void> {
  await nextTick()
  todayPanelRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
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
  await Promise.all([loadMonthLessons(), loadMissedLessons()])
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
  await Promise.all([loadMonthLessons(), loadMissedLessons()])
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
    const inToday = todayLessons.value.some((l) => l.lessonId === lessonId)
    const inMonth = (monthData.value?.lessons ?? []).some((l) => l.lessonId === lessonId)
    const inMissed = (missedData.value?.lessons ?? []).some((l) => l.lessonId === lessonId)
    if (!inToday && !inMonth && !inMissed) {
      ElMessage.info('该课次不在当前日期或列表中，请切换到对应日期/列表后，按页面原有按钮办理')
      return
    }
    guidedLessonId.value = lessonId
    if (!inToday && !inMonth && inMissed) activeTab.value = 'missed'
    await nextTick()
    const sel = `.agent-guided-lesson[data-lesson-id="${lessonId}"]`
    const row =
      (todayPanelRef.value?.querySelector(sel) as HTMLElement | null) ??
      (tabsPanelRef.value?.querySelector(sel) as HTMLElement | null) ??
      (document.querySelector(sel) as HTMLElement | null)
    row?.scrollIntoView?.({ behavior: 'smooth', block: 'center' })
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
    <!-- 场景化问候 + 今日进度 -->
    <section class="wb-hero">
      <div class="hero-inner">
        <div class="hero-copy">
          <div class="hero-eyebrow">
            <span class="eyebrow-dot" />
            {{ heroDate }} · 教学工作台
          </div>
          <h1 class="hero-title">{{ greeting }}，{{ auth.displayName || '老师' }}</h1>
          <p class="hero-sub">{{ heroSub }}</p>
          <div class="hero-actions">
            <button type="button" class="hero-btn primary" @click="scrollToToday">
              <el-icon><Tickets /></el-icon> 处理今日课程 <el-icon><ArrowRight /></el-icon>
            </button>
            <button type="button" class="hero-btn" @click="router.push('/admin/schedule')">
              <el-icon><Calendar /></el-icon> 排课
            </button>
            <button type="button" class="hero-btn" @click="goMissed">
              <el-icon><DataAnalysis /></el-icon> 上月漏点 {{ missedCount }}
            </button>
          </div>
        </div>
        <div class="hero-progress" v-loading="overviewLoading">
          <div class="ring-wrap">
            <svg class="progress-ring" viewBox="0 0 96 96" aria-hidden="true">
              <circle class="ring-track" cx="48" cy="48" r="38" />
              <circle
                class="ring-value"
                cx="48"
                cy="48"
                r="38"
                :stroke-dasharray="RING_LENGTH"
                :stroke-dashoffset="ringOffset"
              />
            </svg>
            <div class="ring-center">
              <strong>{{ todayProgress }}%</strong>
              <span>今日已点</span>
            </div>
          </div>
          <div class="hero-metrics">
            <div class="hero-metric">
              <span>今日 / 已点</span>
              <b>{{ todayDone }} <i>/ {{ todayLessons.length }}</i></b>
            </div>
            <div class="hero-metric">
              <span>待办</span>
              <b>{{ todoCount }} <i>笔</i></b>
            </div>
          </div>
        </div>
      </div>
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
        <section class="focus-card">
          <div class="focus-head">
            <span>待处理聚焦</span>
            <span class="focus-count num">{{ missedCount + (Number(todoCount) || 0) }}</span>
          </div>
          <div class="focus-tiles">
            <button type="button" class="focus-tile" @click="goMissed">
              <span class="tile-icon blue"><el-icon><Calendar /></el-icon></span>
              <span class="tile-body">
                <b class="num">{{ missedCount }}</b>
                <small>上月漏点（节）</small>
              </span>
              <el-icon class="tile-arrow"><ArrowRight /></el-icon>
            </button>
            <button type="button" class="focus-tile" @click="router.push('/admin/refunds')">
              <span class="tile-icon amber"><el-icon><Collection /></el-icon></span>
              <span class="tile-body">
                <b class="num">{{ todoCount }}</b>
                <small>待办退款（笔）</small>
              </span>
              <el-icon class="tile-arrow"><ArrowRight /></el-icon>
            </button>
          </div>
        </section>
        <TodoPanel
          :todos="overview?.todos ?? []"
          :missed-count="missedCount"
          :missed-month="missedData?.month"
          :loading="overviewLoading"
          @open-missed="goMissed"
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
        <div class="rhythm" title="本月各周课次数">
          <span class="rhythm-label">本月节奏 · {{ monthLabel(monthData?.month) }}</span>
          <div class="rhythm-bars">
            <div v-for="bar in rhythmBars" :key="bar.label" class="rhythm-col" :title="`${bar.label}：${bar.count} 节`">
              <span class="rhythm-bar" :style="{ height: Math.max(4, bar.pct) + '%' }" />
              <small>{{ bar.label }}</small>
            </div>
          </div>
        </div>
      </div>
      <MonthLessonsPanel
        v-if="activeTab === 'month'"
        :data="monthData"
        :subjects="subjectsStore.enabled"
        :subject-id="monthSubjectId"
        :loading="monthLoading"
        :guided-lesson-id="guidedLessonId"
        @update:subject-id="onSubjectChange"
        @complete="openComplete"
        @partial="openPartial"
        @leave="openLeave"
      />
      <MissedLessonsPanel
        v-else
        :data="missedData"
        :loading="missedLoading"
        :guided-lesson-id="guidedLessonId"
        @complete="openComplete"
        @partial="openPartial"
        @leave="openLeave"
      />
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
  gap: 16px;
  overflow-y: auto;
}
.wb-hero,
.wb-main-grid,
.wb-lower {
  flex-shrink: 0;
}

/* 场景化 Hero：深墨蓝 + 细网格 + 蓝色光晕，克制不花哨 */
.wb-hero {
  position: relative;
  overflow: hidden;
  border-radius: 8px;
  padding: 24px 28px;
  background: radial-gradient(circle at 82% 20%, rgba(56, 116, 255, 0.32), transparent 46%),
    linear-gradient(120deg, #101a2d 0%, #152544 58%, #1b3157 100%);
  color: #fff;
}
.wb-hero::before {
  content: '';
  position: absolute;
  inset: 0;
  background-image: linear-gradient(rgba(255, 255, 255, 0.035) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.035) 1px, transparent 1px);
  background-size: 28px 28px;
  pointer-events: none;
}
.hero-inner {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
}
.hero-eyebrow {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #a8bce0;
  letter-spacing: 0.04em;
}
.eyebrow-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #4ade80;
  box-shadow: 0 0 0 3px rgba(74, 222, 128, 0.18);
}
.hero-title {
  margin: 8px 0 6px;
  font-size: 26px;
  font-weight: 600;
  letter-spacing: -0.01em;
  line-height: 1.25;
}
.hero-sub {
  margin: 0;
  font-size: 13px;
  color: #b9c8e3;
}
.hero-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 18px;
  flex-wrap: wrap;
}
.hero-btn {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 32px;
  padding: 0 14px;
  border: 1px solid rgba(255, 255, 255, 0.18);
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.06);
  color: #e6eefb;
  font-size: 13px;
  cursor: pointer;
  transition: background 0.15s, border-color 0.15s, transform 0.15s;
}
.hero-btn:hover {
  background: rgba(255, 255, 255, 0.14);
  border-color: rgba(255, 255, 255, 0.32);
  transform: translateY(-1px);
}
.hero-btn.primary {
  background: #2b62e6;
  border-color: #2b62e6;
  color: #fff;
  font-weight: 500;
}
.hero-btn.primary:hover {
  background: #3b71f0;
}
.hero-progress {
  display: flex;
  align-items: center;
  gap: 18px;
  flex-shrink: 0;
  position: relative;
}
.ring-wrap {
  position: relative;
  width: 96px;
  height: 96px;
  flex-shrink: 0;
}
.progress-ring {
  width: 96px;
  height: 96px;
  transform: rotate(-90deg);
}
.ring-track {
  fill: none;
  stroke: rgba(255, 255, 255, 0.12);
  stroke-width: 7;
}
.ring-value {
  fill: none;
  stroke: #4ade80;
  stroke-width: 7;
  stroke-linecap: round;
  transition: stroke-dashoffset 0.4s ease;
}
.ring-center {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
  pointer-events: none;
}
.ring-center strong {
  display: block;
  font-size: 20px;
  font-variant-numeric: tabular-nums;
  line-height: 1.2;
}
.ring-center span {
  font-size: 11px;
  color: #a8bce0;
}
.hero-metrics {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-left: 18px;
  border-left: 1px solid rgba(255, 255, 255, 0.14);
}
.hero-metric span {
  display: block;
  font-size: 11px;
  color: #a8bce0;
}
.hero-metric b {
  display: block;
  font-size: 18px;
  font-variant-numeric: tabular-nums;
  margin-top: 2px;
}
.hero-metric i {
  font-size: 12px;
  font-style: normal;
  font-weight: 400;
  color: #a8bce0;
}

.wb-main-grid {
  margin-top: 0;
}
.wb-side-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}
.focus-card {
  background: #fff;
  border: 1px solid #e5e6eb;
  border-radius: 6px;
  padding: 14px 16px;
}
.focus-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  font-weight: 600;
  color: #1d2129;
  margin-bottom: 12px;
}
.focus-count {
  font-size: 12px;
  font-weight: 500;
  color: #86909c;
  background: #f2f3f5;
  padding: 1px 8px;
  border-radius: 10px;
}
.focus-tiles {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}
.focus-tile {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px;
  border: 1px solid #e5e6eb;
  border-radius: 6px;
  background: #fafbfc;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s, transform 0.15s;
}
.focus-tile:hover {
  border-color: #b9cdfb;
  background: #f4f8ff;
  transform: translateY(-1px);
}
.tile-icon {
  width: 32px;
  height: 32px;
  border-radius: 6px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.tile-icon.blue {
  background: #eaeffd;
  color: #2b62e6;
}
.tile-icon.amber {
  background: #fff4e2;
  color: #b25e09;
}
.tile-body {
  min-width: 0;
}
.tile-body b {
  display: block;
  font-size: 20px;
  line-height: 1.2;
  color: #1d2129;
}
.tile-body small {
  display: block;
  font-size: 11px;
  color: #86909c;
  margin-top: 2px;
}
.tile-arrow {
  margin-left: auto;
  color: #a8abb2;
  font-size: 12px;
}

.wb-lower {
  background: #fff;
  border: 1px solid #e5e6eb;
  border-radius: 6px;
  overflow: hidden;
}
.lower-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  padding: 12px 16px;
  border-bottom: 1px solid #e5e6eb;
  flex-wrap: wrap;
}
.lower-tabs {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  background: #f2f3f5;
  padding: 3px;
  border-radius: 6px;
}
.lower-tabs button {
  border: none;
  background: transparent;
  padding: 0 14px;
  height: 30px;
  border-radius: 4px;
  color: #4e5969;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background 0.15s, color 0.15s;
}
.lower-tabs button.active {
  background: #fff;
  color: #2b62e6;
  box-shadow: 0 1px 2px rgba(29, 33, 41, 0.08);
}
.tab-badge {
  margin-left: 6px;
  font-size: 11px;
  color: #86909c;
  font-weight: 400;
}
.rhythm {
  display: flex;
  align-items: flex-end;
  gap: 12px;
}
.rhythm-label {
  font-size: 12px;
  color: #86909c;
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
  background: linear-gradient(180deg, #6b91ee, #2b62e6);
  transition: height 0.3s ease;
}
.rhythm-col small {
  font-size: 10px;
  color: #a8abb2;
}
/* 助手 daily 引导定位的高亮行（不改变任何操作按钮/权限） */
:deep(.agent-guided-lesson) {
  background: var(--el-color-warning-light-9, #fdf6ec) !important;
  box-shadow: inset 3px 0 0 var(--el-color-warning, #e6a23c);
}
</style>
