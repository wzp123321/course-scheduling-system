<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { init as initChart, use as useCharts } from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { getDashboardStats, getDashboardTrend } from '@/api/dashboard'
import { getOnboardingStatus } from '@/api/auth'
import { listLessons } from '@/api/lesson'
import MonthSwitcher from '@/components/MonthSwitcher.vue'
import OnboardingChecklist from '@/components/OnboardingChecklist.vue'
import StatCard from '@/components/StatCard.vue'
import StatusTag from '@/components/StatusTag.vue'
import type { DashboardStatsVO, DashboardTrendMonthVO } from '@/types/dashboard'
import type { LessonListItemVO } from '@/types/lesson'
import type { OnboardingStatusVO } from '@/types/teacher'
import { currentMonth, monthLabel } from '@/utils/date'
import { formatYuan } from '@/utils/money'
import { useAgentContextStore } from '@/stores/agentContext'
import { useAuthStore } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'
import { monthQuery } from '@/utils/agent'

useCharts([LineChart, BarChart, PieChart, GridComponent, TooltipComponent, LegendComponent, CanvasRenderer])

/**
 * 首页（管理后台默认落地页）：月份切换 + 四项指标卡 + 四张 ECharts 图表（近 6 个月排课与完成趋势、
 * 近 6 个月实际收入趋势、课次状态分布、学生课时排行）+ 最近课次。
 * 指标取自 dashboard/stats，趋势取自 dashboard/trend（以所选月份为末月，一次请求 6 个月），
 * 分布与排行由同月课次列表前端聚合，均为真实数据。
 */
type ChartInstance = ReturnType<typeof initChart>

interface ChartPalette {
  primary: string
  success: string
  warning: string
  danger: string
  info: string
  textPrimary: string
  textRegular: string
  textSecondary: string
  borderLight: string
  splitLine: string
  tooltipBg: string
}

interface StatusRow {
  key: string
  code: string
  paused: boolean
  label: string
  count: number
}

interface StudentRow {
  name: string
  count: number
}

/** 读取当前主题的 CSS 变量（浅色 / 深色由 html.dark 切换，变量值随主题变化） */
const readCssVar = (name: string): string => {
  const value = getComputedStyle(document.documentElement).getPropertyValue(name).trim()
  return value || `var(${name})`
};

/** 图表配色全部从 CSS 变量派生（design-detail §4.4），不写死裸色值 */
const readPalette = (): ChartPalette => {
  return {
    primary: readCssVar('--el-color-primary'),
    success: readCssVar('--el-color-success'),
    warning: readCssVar('--el-color-warning'),
    danger: readCssVar('--el-color-danger'),
    info: readCssVar('--el-color-info'),
    textPrimary: readCssVar('--el-text-color-primary'),
    textRegular: readCssVar('--el-text-color-regular'),
    textSecondary: readCssVar('--el-text-color-secondary'),
    borderLight: readCssVar('--el-border-color-light'),
    splitLine: readCssVar('--el-border-color-lighter'),
    tooltipBg: readCssVar('--el-bg-color-overlay'),
  }
};

const tooltipBase = (palette: ChartPalette) => {
  return {
    backgroundColor: palette.tooltipBg,
    borderColor: palette.borderLight,
    textStyle: { color: palette.textPrimary, fontSize: 12 },
  }
};

const categoryAxis = (months: DashboardTrendMonthVO[], palette: ChartPalette) => {
  return {
    type: 'category',
    data: months.map((item) => item.month),
    axisTick: { show: false },
    axisLine: { lineStyle: { color: palette.borderLight } },
    axisLabel: { color: palette.textSecondary, fontSize: 12 },
  }
};

const buildLessonsTrendOption = (months: DashboardTrendMonthVO[], palette: ChartPalette) => {
  return {
    color: [palette.primary, palette.success],
    tooltip: { trigger: 'axis', ...tooltipBase(palette) },
    legend: {
      top: 4,
      right: 8,
      itemWidth: 12,
      itemHeight: 8,
      textStyle: { color: palette.textRegular, fontSize: 12 },
    },
    grid: { left: 8, right: 16, top: 40, bottom: 8, containLabel: true },
    xAxis: categoryAxis(months, palette),
    yAxis: {
      type: 'value',
      minInterval: 1,
      axisLabel: { color: palette.textSecondary, fontSize: 12 },
      splitLine: { lineStyle: { color: palette.splitLine } },
    },
    series: [
      {
        name: '排课节数',
        type: 'line',
        smooth: true,
        symbolSize: 6,
        lineStyle: { width: 2 },
        data: months.map((item) => item.scheduledLessons),
      },
      {
        name: '已完成节数',
        type: 'line',
        smooth: true,
        symbolSize: 6,
        lineStyle: { width: 2 },
        data: months.map((item) => item.completedLessons),
      },
    ],
  }
};

const buildIncomeTrendOption = (months: DashboardTrendMonthVO[], palette: ChartPalette) => {
  return {
    color: [palette.success],
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      valueFormatter: (value: unknown) => formatYuan(Number(value)),
      ...tooltipBase(palette),
    },
    grid: { left: 8, right: 16, top: 20, bottom: 8, containLabel: true },
    xAxis: categoryAxis(months, palette),
    yAxis: {
      type: 'value',
      axisLabel: {
        color: palette.textSecondary,
        fontSize: 12,
        formatter: (value: number) => formatYuan(value),
      },
      splitLine: { lineStyle: { color: palette.splitLine } },
    },
    series: [
      {
        name: '实际收入',
        type: 'bar',
        barMaxWidth: 24,
        itemStyle: { color: palette.success, borderRadius: [3, 3, 0, 0] },
        data: months.map((item) => item.actualIncome),
      },
    ],
  }
};

/** 课次状态 → 语义色（与 StatusTag 的标签语义保持一致） */
const statusColor = (row: StatusRow, palette: ChartPalette): string => {
  if (row.paused) return palette.warning
  switch (row.code) {
    case 'PENDING':
      return palette.primary
    case 'COMPLETED':
      return palette.success
    case 'PARTIAL':
    case 'DEFERRED_PENDING':
      return palette.warning
    case 'CANCELLED':
      return palette.danger
    case 'LEAVE':
    case 'DEFERRED_SCHEDULED':
    case 'RESCHEDULED':
      return palette.info
    default:
      return palette.textSecondary
  }
};

const buildStatusPieOption = (rows: StatusRow[], palette: ChartPalette) => {
  return {
    tooltip: { trigger: 'item', formatter: '{b}：{c} 节（{d}%）', ...tooltipBase(palette) },
    series: [
      {
        name: '课次状态',
        type: 'pie',
        radius: ['42%', '68%'],
        center: ['50%', '52%'],
        avoidLabelOverlap: true,
        itemStyle: { borderColor: palette.tooltipBg, borderWidth: 2 },
        label: { color: palette.textRegular, fontSize: 12, formatter: '{b} {c} 节' },
        labelLine: { lineStyle: { color: palette.borderLight } },
        data: rows.map((row) => ({
          name: row.label,
          value: row.count,
          itemStyle: { color: statusColor(row, palette) },
        })),
      },
    ],
  }
};

const buildStudentRankOption = (rows: StudentRow[], palette: ChartPalette) => {
  return {
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, ...tooltipBase(palette) },
    grid: { left: 8, right: 32, top: 12, bottom: 8, containLabel: true },
    xAxis: {
      type: 'value',
      minInterval: 1,
      axisLabel: { color: palette.textSecondary, fontSize: 12 },
      splitLine: { lineStyle: { color: palette.splitLine } },
    },
    yAxis: {
      type: 'category',
      inverse: true,
      data: rows.map((row) => row.name),
      axisTick: { show: false },
      axisLine: { lineStyle: { color: palette.borderLight } },
      axisLabel: { color: palette.textRegular, fontSize: 12 },
    },
    series: [
      {
        name: '课次节数',
        type: 'bar',
        barMaxWidth: 18,
        itemStyle: { color: palette.primary, borderRadius: [0, 3, 3, 0] },
        label: { show: true, position: 'right', color: palette.textRegular, fontSize: 12 },
        data: rows.map((row) => row.count),
      },
    ],
  }
};

const month = ref(currentMonth())
const agentContext = useAgentContextStore()
const auth = useAuthStore()
const themeStore = useThemeStore()
const CONTEXT_OWNER = 'admin-dashboard'
const stats = ref<DashboardStatsVO | null>(null)
const onboarding = ref<OnboardingStatusVO | null>(null)
const trendMonths = ref<DashboardTrendMonthVO[]>([])
const lessons = ref<LessonListItemVO[]>([])
const loading = ref(false)
const loadError = ref(false)
let seq = 0

const lessonsTrendRef = ref<HTMLDivElement | null>(null)
const incomeTrendRef = ref<HTMLDivElement | null>(null)
const statusPieRef = ref<HTMLDivElement | null>(null)
const studentRankRef = ref<HTMLDivElement | null>(null)

let lessonsChart: ChartInstance | null = null
let incomeChart: ChartInstance | null = null
let statusChart: ChartInstance | null = null
let rankChart: ChartInstance | null = null

// 助手页面上下文（design-detail §10.6.1）：仅 routeName + 当前首页月份
watch(
  month,
  (value) => {
    agentContext.setPageContext(CONTEXT_OWNER, {
      routeName: 'admin-dashboard',
      month: monthQuery(value) ?? undefined,
    })
  },
  { immediate: true },
)

const scheduledCount = computed<string | number>(() => stats.value?.scheduledLessonCount ?? '—')
const completedCount = computed<string | number>(() => stats.value?.completedLessonCount ?? '—')
const income = computed(() => (stats.value ? formatYuan(stats.value.actualIncome) : '—'))
const activeCount = computed<string | number>(() => stats.value?.activeStudentCount ?? '—')

/** 状态分布：按状态码 + 暂停待排聚合，保持与 StatusTag 一致的语义色 */
const statusRows = computed<StatusRow[]>(() => {
  const map = new Map<string, StatusRow>()
  for (const l of lessons.value) {
    const paused = l.status === 'PENDING' && l.pausedPending
    const key = `${l.status}:${paused ? 'PAUSED' : 'NORMAL'}`
    const existing = map.get(key)
    if (existing) {
      existing.count += 1
    } else {
      map.set(key, {
        key,
        code: l.status,
        paused,
        label: l.statusLabel || (paused ? '暂停待排' : l.status),
        count: 1,
      })
    }
  }
  return [...map.values()].sort((a, b) => b.count - a.count)
})

/** 学生课时排行：按月内课次节数降序，取前 6 */
const studentRows = computed<StudentRow[]>(() => {
  const map = new Map<string, number>()
  for (const l of lessons.value) {
    map.set(l.studentName, (map.get(l.studentName) ?? 0) + 1)
  }
  return [...map.entries()]
    .map(([name, count]) => ({ name, count }))
    .sort((a, b) => b.count - a.count)
    .slice(0, 6)
})

/** 最近课次：按月内日期倒序，取前 8 */
const recentLessons = computed(() =>
  [...lessons.value]
    .sort((a, b) => (b.lessonDate || '').localeCompare(a.lessonDate || ''))
    .slice(0, 8),
)

const hasLessonTrend = computed(() =>
  trendMonths.value.some((item) => item.scheduledLessons > 0 || item.completedLessons > 0),
)
const hasIncomeTrend = computed(() => trendMonths.value.some((item) => item.actualIncome > 0))
const hasStatusData = computed(() => statusRows.value.length > 0)
const hasStudentRank = computed(() => studentRows.value.length > 0)

const initCharts = (): void => {
  if (!lessonsChart && lessonsTrendRef.value) lessonsChart = initChart(lessonsTrendRef.value)
  if (!incomeChart && incomeTrendRef.value) incomeChart = initChart(incomeTrendRef.value)
  if (!statusChart && statusPieRef.value) statusChart = initChart(statusPieRef.value)
  if (!rankChart && studentRankRef.value) rankChart = initChart(studentRankRef.value)
};

/** 按当前数据与主题重绘四张图；无数据的图清空而不是画 0 值图（空态由模板文案说明） */
const updateCharts = (): void => {
  if (loadError.value) return
  initCharts()
  const palette = readPalette()
  if (lessonsChart) {
    if (hasLessonTrend.value) lessonsChart.setOption(buildLessonsTrendOption(trendMonths.value, palette), true)
    else lessonsChart.clear()
  }
  if (incomeChart) {
    if (hasIncomeTrend.value) incomeChart.setOption(buildIncomeTrendOption(trendMonths.value, palette), true)
    else incomeChart.clear()
  }
  if (statusChart) {
    if (hasStatusData.value) statusChart.setOption(buildStatusPieOption(statusRows.value, palette), true)
    else statusChart.clear()
  }
  if (rankChart) {
    if (hasStudentRank.value) rankChart.setOption(buildStudentRankOption(studentRows.value, palette), true)
    else rankChart.clear()
  }
};

const disposeCharts = (): void => {
  for (const chart of [lessonsChart, incomeChart, statusChart, rankChart]) chart?.dispose()
  lessonsChart = null
  incomeChart = null
  statusChart = null
  rankChart = null
};

/** 后端每页上限 100，按页拉全量再做前端聚合（仅当月课次，不用于趋势） */
const LESSON_PAGE_SIZE = 100
const MAX_LESSON_PAGES = 20

const fetchMonthLessons = async (targetMonth: string): Promise<LessonListItemVO[]> => {
  const first = await listLessons({ month: targetMonth, page: 1, size: LESSON_PAGE_SIZE })
  const all = [...first.list]
  const pages = Math.min(Math.ceil(first.total / LESSON_PAGE_SIZE), MAX_LESSON_PAGES)
  if (pages <= 1) return all
  const rest = await Promise.all(
    Array.from({ length: pages - 1 }, (_, i) =>
      listLessons({ month: targetMonth, page: i + 2, size: LESSON_PAGE_SIZE }),
    ),
  )
  for (const res of rest) all.push(...res.list)
  return all
};

const fetchData = async (): Promise<void> => {
  const mine = ++seq
  loading.value = true
  loadError.value = false
  try {
    const [statRes, trendRes, monthLessons] = await Promise.all([
      getDashboardStats(month.value),
      getDashboardTrend(month.value),
      fetchMonthLessons(month.value),
    ])
    if (mine !== seq) return
    stats.value = statRes
    trendMonths.value = trendRes.months ?? []
    lessons.value = monthLessons
    await nextTick()
    if (mine !== seq) return
    updateCharts()
  } catch {
    // 失败态清空上一个查询条件的指标、图表与列表，不保留旧数据冒充当前结果
    if (mine !== seq) return
    stats.value = null
    trendMonths.value = []
    lessons.value = []
    loadError.value = true
    disposeCharts()
  } finally {
    if (mine === seq) loading.value = false
  }
};

watch(month, () => { void fetchData() }, { immediate: true })

/** 上手清单完成态：仅画像完善且未关闭清单时请求；失败或未返回时不渲染清单，首页其余照常 */
const fetchOnboarding = async (): Promise<void> => {
  if (!auth.profileCompleted || auth.teacher?.adminChecklistDismissedAt) {
    onboarding.value = null
    return
  }
  try {
    onboarding.value = (await getOnboardingStatus()) ?? null
  } catch {
    onboarding.value = null
  }
};

watch(
  () => [auth.profileCompleted, auth.teacher?.adminChecklistDismissedAt] as const,
  () => { void fetchOnboarding() },
  { immediate: true },
)

// 主题切换后 CSS 变量值变化，重新读取配色并重绘（不销毁重建实例）
watch(
  () => themeStore.theme,
  async () => {
    await nextTick()
    updateCharts()
  },
)

onBeforeUnmount(() => {
  disposeCharts()
  agentContext.clearPageContext(CONTEXT_OWNER)
})
</script>

<template>
  <div class="dashboard-page" v-loading="loading">
    <OnboardingChecklist :status="onboarding" />
    <div class="sched-bar">
      <MonthSwitcher v-model="month" />
    </div>

    <div class="stats">
      <StatCard label="本月排课节数" :value="scheduledCount" unit="节" foot="含顺延与补课" />
      <StatCard label="本月已完成节数" :value="completedCount" unit="节" foot="部分上课计 1 节" />
      <StatCard label="本月实际收入" :value="income" foot="按收款日期统计" accent="success" />
      <StatCard label="在读学生数" :value="activeCount" unit="人" foot="与月份无关" />
    </div>

    <div v-if="loadError" class="panel error-panel" role="alert">
      <el-result
        icon="error"
        title="首页数据加载失败"
        :sub-title="`${monthLabel(month)}的指标、趋势图表与最近课次未能加载，请检查网络后重试。`"
      >
        <template #extra>
          <el-button type="primary" @click="fetchData">重试</el-button>
        </template>
      </el-result>
    </div>

    <template v-else>
      <div class="ana-grid">
        <div class="panel">
          <div class="panel-head br">
            <div class="panel-title-wrap">
              <span class="panel-title">近 6 个月排课与完成趋势</span>
              <span class="panel-sub">以 {{ monthLabel(month) }} 为末月</span>
            </div>
          </div>
          <div class="chart-body">
            <div ref="lessonsTrendRef" class="chart-canvas" />
            <div v-if="!hasLessonTrend" class="chart-empty">
              <el-empty description="近 6 个月暂无排课与完成数据" :image-size="64" />
            </div>
          </div>
        </div>

        <div class="panel">
          <div class="panel-head br">
            <div class="panel-title-wrap">
              <span class="panel-title">近 6 个月实际收入趋势</span>
              <span class="panel-sub">以 {{ monthLabel(month) }} 为末月</span>
            </div>
          </div>
          <div class="chart-body">
            <div ref="incomeTrendRef" class="chart-canvas" />
            <div v-if="!hasIncomeTrend" class="chart-empty">
              <el-empty description="近 6 个月暂无实收数据" :image-size="64" />
            </div>
          </div>
        </div>

        <div class="panel">
          <div class="panel-head br">
            <span class="panel-title">课次状态分布</span>
          </div>
          <div class="chart-body">
            <div ref="statusPieRef" class="chart-canvas" />
            <div v-if="!hasStatusData" class="chart-empty">
              <el-empty description="本月暂无课次" :image-size="64" />
            </div>
          </div>
        </div>

        <div class="panel">
          <div class="panel-head br">
            <span class="panel-title">学生课时排行</span>
          </div>
          <div class="chart-body">
            <div ref="studentRankRef" class="chart-canvas" />
            <div v-if="!hasStudentRank" class="chart-empty">
              <el-empty description="本月暂无课次" :image-size="64" />
            </div>
          </div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head br">
          <span class="panel-title">最近课次</span>
        </div>
        <el-table :data="recentLessons" style="width: 100%">
          <template #empty>
            <div class="empty-line">本月暂无课次</div>
          </template>
          <el-table-column label="日期" width="112">
            <template #default="{ row }"><span class="num">{{ row.lessonDate }}</span></template>
          </el-table-column>
          <el-table-column label="时段" width="128">
            <template #default="{ row }">
              <span class="num">{{ row.slotStart }}–{{ row.slotEnd }}</span>
            </template>
          </el-table-column>
          <el-table-column label="学生" width="100" prop="studentName" />
          <el-table-column label="学科" width="84" prop="subjectName" />
          <el-table-column label="状态" width="112">
            <template #default="{ row }">
              <StatusTag kind="lesson" :code="row.status" :label="row.statusLabel" :paused="row.pausedPending" />
            </template>
          </el-table-column>
          <el-table-column label="备注">
            <template #default="{ row }">
              <span class="muted">{{ row.remark || '—' }}</span>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </template>
  </div>
</template>

<style scoped>
.dashboard-page {
  /* 内容超出时随 .page 纵向滚动，不允许把底部表格压缩裁切 */
  flex: 1 0 auto;
  display: flex;
  flex-direction: column;
}
.dashboard-page > * {
  flex-shrink: 0;
}
.panel-head {
  min-height: 42px;
  padding: 8px 14px;
}
.chart-body {
  position: relative;
  padding: 8px 12px 12px;
}
.chart-canvas {
  width: 100%;
  height: 260px;
}
.chart-empty {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--el-bg-color);
}
</style>
