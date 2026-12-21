<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { transferRefundPending } from '@/api/billing'
import { ApiError } from '@/api/error'
import { cleanParams } from '@/api/request'
import { getWorkbenchMissedLessons, getWorkbenchMonthLessons, getWorkbenchOverview } from '@/api/workbench'
import OpConfirmDialog from '@/components/OpConfirmDialog.vue'
import CompleteLessonDialog from '@/components/lesson/CompleteLessonDialog.vue'
import LeaveLessonDialog from '@/components/lesson/LeaveLessonDialog.vue'
import PartialLessonDialog from '@/components/lesson/PartialLessonDialog.vue'
import StatCard from '@/components/StatCard.vue'
import { useSubjectsStore } from '@/stores/subjects'
import type { RefundPendingVO } from '@/types/billing'
import type { OpConfirmPayload } from '@/types/common'
import type { LessonActionTarget } from '@/types/lesson'
import type {
  WorkbenchLessonVO,
  WorkbenchMissedLessonsVO,
  WorkbenchMonthLessonsVO,
  WorkbenchOverviewVO,
} from '@/types/workbench'
import { monthLabel } from '@/utils/date'
import { formatYuan } from '@/utils/money'
import MissedLessonsPanel from './components/MissedLessonsPanel.vue'
import MonthLessonsPanel from './components/MonthLessonsPanel.vue'
import TodayLessonsPanel from './components/TodayLessonsPanel.vue'
import TodoPanel from './components/TodoPanel.vue'
import { toActionTarget } from './workbenchLogic'

/**
 * 今日工作台（frontend-design §4.9 / 任务 7.4 / spec workbench）：
 * 顶部仅三项今日相关指标；今日课表、本月排课、上月漏点三处共用完成 / 部分上课 / 请假弹窗；
 * 待办为未挂账退款，处理后刷新全部面板。operable 一律以服务端响应为准。
 */
const subjectsStore = useSubjectsStore()

const overview = ref<WorkbenchOverviewVO | null>(null)
const overviewLoading = ref(false)
const monthData = ref<WorkbenchMonthLessonsVO | null>(null)
const monthLoading = ref(false)
const missedData = ref<WorkbenchMissedLessonsVO | null>(null)
const missedLoading = ref(false)
const monthSubjectId = ref(0)
const activeTab = ref<'month' | 'missed'>('month')
const tabsPanelRef = ref<HTMLElement | null>(null)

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
const todayCount = computed<string | number>(() => stats.value?.todayLessonCount ?? '—')
const pendingCount = computed<string | number>(() => stats.value?.monthPendingCount ?? '—')
const todoCount = computed<string | number>(() => stats.value?.todoCount ?? '—')
const todayFoot = computed(() => (overview.value?.date ? `${overview.value.date} 今天要上的课` : '今天要上的课'))
const missedTabLabel = computed(() => `上月漏点（${missedData.value?.total ?? 0} 节）`)
const transferHint = computed(() => {
  const t = transferState.todo
  if (!t) return ''
  return `${t.studentName} · ${t.subjectName} · 来源 ${monthLabel(t.sourceMonth)} 部分上课少上折价 ${formatYuan(t.amount)}；请确认已线下转账给家长，标记后本笔从待办清除。`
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

/** 任一写操作成功后刷新全部关联面板（课次状态与三项指标随之更新） */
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

/** 课次操作成功或状态已失效：关弹窗 + 全部刷新 */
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
    // 已被他端处理：请求层提示后关闭并刷新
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
</script>

<template>
  <div class="wb-page">
    <div class="stats c3" v-loading="overviewLoading">
      <StatCard label="今日课程数" :value="todayCount" unit="节" :foot="todayFoot" />
      <StatCard label="本月待点完成数" :value="pendingCount" unit="节" foot="本月已过日期、仍为待上课" />
      <StatCard label="待办数" :value="todoCount" unit="笔" foot="未挂账退款待处理" />
    </div>

    <div class="wb-grid">
      <TodayLessonsPanel
        :lessons="overview?.todayLessons ?? []"
        :date="overview?.date"
        :loading="overviewLoading"
        @complete="openComplete"
        @partial="openPartial"
        @leave="openLeave"
      />
      <TodoPanel
        :todos="overview?.todos ?? []"
        :missed-count="stats?.missedCount ?? 0"
        :missed-month="missedData?.month"
        :loading="overviewLoading"
        @open-missed="goMissed"
        @transfer="openTransfer"
      />
    </div>

    <div ref="tabsPanelRef" class="panel wb-tabs-wrap">
      <el-tabs v-model="activeTab" class="wb-tabs">
        <el-tab-pane label="本月排课" name="month">
          <MonthLessonsPanel
            :data="monthData"
            :subjects="subjectsStore.enabled"
            :subject-id="monthSubjectId"
            :loading="monthLoading"
            @update:subject-id="onSubjectChange"
            @complete="openComplete"
            @partial="openPartial"
            @leave="openLeave"
          />
        </el-tab-pane>
        <el-tab-pane :label="missedTabLabel" name="missed">
          <MissedLessonsPanel
            :data="missedData"
            :loading="missedLoading"
            @complete="openComplete"
            @partial="openPartial"
            @leave="openLeave"
          />
        </el-tab-pane>
      </el-tabs>
    </div>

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
.wb-tabs-wrap {
  margin-top: 12px;
}
.wb-tabs :deep(.el-tabs__header) {
  margin: 0;
  padding: 0 16px;
}
.wb-tabs :deep(.el-tabs__content) {
  padding: 0;
}
.wb-tabs :deep(.panel) {
  border: none;
  border-top: 1px solid #f0f1f3;
  border-radius: 0;
}
.stats {
  min-height: 96px;
}
</style>
