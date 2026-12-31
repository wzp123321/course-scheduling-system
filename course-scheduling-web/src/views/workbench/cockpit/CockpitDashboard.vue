<script setup lang="ts">
/**
 * 驾驶舱首屏（工作台默认视图）：问候条 + 4 KPI + 今日课表时间轴 + 待办三层分组 + 环形图/趋势柱图。
 * 数据全部来自既有接口（workbench overview / dashboard stats / dashboard trend / month-summary），无新接口。
 * 上课办理等写操作不在驾驶舱内嵌，时间轴整行跳转「今日课程」视图完成。
 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { storeToRefs } from 'pinia'
import { getDashboardStats, getDashboardTrend } from '@/api/dashboard'
import { getWorkbenchMonthSummary, getWorkbenchOverview } from '@/api/workbench'
import { currentMonth, todayCnLabel, todayStr } from '@/utils/date'
import { formatYuan } from '@/utils/money'
import { useAuthStore } from '@/stores/auth'
import { useCountUp } from '@/composables/useCountUp'
import type { DashboardStatsVO, DashboardTrendVO } from '@/types/dashboard'
import type { WorkbenchMonthSummaryVO, WorkbenchOverviewVO } from '@/types/workbench'
import StatusDonut from './StatusDonut.vue'
import WeekBars from './WeekBars.vue'
import TodayTimeline from './TodayTimeline.vue'
import TodoStack from './TodoStack.vue'

const router = useRouter()
const auth = useAuthStore()
const { displayName } = storeToRefs(auth)

const overview = ref<WorkbenchOverviewVO | null>(null)
const overviewLoading = ref(true)
const overviewError = ref('')
const stats = ref<DashboardStatsVO | null>(null)
const statsLoading = ref(true)
const statsError = ref('')
const trend = ref<DashboardTrendVO | null>(null)
const trendLoading = ref(true)
const trendError = ref('')
const summary = ref<WorkbenchMonthSummaryVO | null>(null)
const summaryLoading = ref(true)
const summaryError = ref('')

const month = currentMonth()

async function loadAll(): Promise<void> {
  overviewLoading.value = true
  statsLoading.value = true
  trendLoading.value = true
  summaryLoading.value = true
  overviewError.value = ''
  statsError.value = ''
  trendError.value = ''
  summaryError.value = ''
  const results = await Promise.allSettled([
    getWorkbenchOverview(),
    getDashboardStats(month),
    getDashboardTrend(month),
    getWorkbenchMonthSummary({ month }),
  ])
  if (results[0].status === 'fulfilled') {
    overview.value = results[0].value
  } else {
    overviewError.value = '工作台数据加载失败'
  }
  if (results[1].status === 'fulfilled') {
    stats.value = results[1].value
  } else {
    statsError.value = '本月指标加载失败'
  }
  if (results[2].status === 'fulfilled') {
    trend.value = results[2].value
  } else {
    trendError.value = '趋势数据加载失败'
  }
  if (results[3].status === 'fulfilled') {
    summary.value = results[3].value
  } else {
    summaryError.value = '课次分布加载失败'
  }
  overviewLoading.value = false
  statsLoading.value = false
  trendLoading.value = false
  summaryLoading.value = false
}

function retryFailed(): void {
  void loadAll()
}

/* ---------- 问候条 ---------- */
const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深了'
  if (hour < 9) return '早上好'
  if (hour < 12) return '上午好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})
const todayCount = computed(() => overview.value?.stats.todayLessonCount ?? 0)
const todoCount = computed(() => overview.value?.stats.todoCount ?? 0)
const todayLabel = todayCnLabel()

/* ---------- KPI（dashboard-stats 口径 + 趋势环比） ---------- */
const scheduledCount = computed(() => stats.value?.scheduledLessonCount ?? 0)
const completedCount = computed(() => stats.value?.completedLessonCount ?? 0)
const activeStudents = computed(() => stats.value?.activeStudentCount ?? 0)
const incomeYuan = computed(() => (stats.value ? Math.round(stats.value.actualIncome / 100) : 0))

const { display: kpiScheduled } = useCountUp(scheduledCount)
const { display: kpiCompleted } = useCountUp(completedCount)
const { display: kpiStudents } = useCountUp(activeStudents)
const { display: kpiIncome } = useCountUp(incomeYuan, {
  format: (v) => formatYuan(Math.round(v) * 100),
})

/** 环比：本月 vs 上月（trend 固定 6 条升序，末条为本月） */
const incomeDelta = computed(() => {
  const months = trend.value?.months ?? []
  if (months.length < 2) return null
  const prev = months[months.length - 2].actualIncome
  const cur = months[months.length - 1].actualIncome
  if (prev <= 0) return null
  const pct = Math.round(((cur - prev) / prev) * 1000) / 10
  return { pct, up: pct >= 0 }
})
const lessonsDelta = computed(() => {
  const months = trend.value?.months ?? []
  if (months.length < 2) return null
  const prev = months[months.length - 2].completedLessons
  const cur = months[months.length - 1].completedLessons
  if (prev <= 0) return null
  const pct = Math.round(((cur - prev) / prev) * 1000) / 10
  return { pct, up: pct >= 0 }
})

/* ---------- 环形图（month-summary 口径派生三态） ---------- */
const donutSegments = computed(() => {
  const s = summary.value
  if (!s) return []
  const taught = s.taughtCount
  const partial = s.partialCount
  const pending = Math.max(s.scheduledCount - taught - partial, 0)
  return [
    { label: '已完成', value: taught, color: 'var(--el-color-success)' },
    { label: '部分上课', value: partial, color: 'var(--el-color-warning)' },
    { label: '待上课', value: pending, color: 'var(--el-color-primary)' },
  ]
})
const donutTotal = computed(() => summary.value?.scheduledCount ?? 0)

/* ---------- 趋势柱图（近 6 个月已完成节数） ---------- */
const barData = computed(() =>
  (trend.value?.months ?? []).map((m, i, arr) => ({
    label: `${Number(m.month.slice(5))}月`,
    value: m.completedLessons,
    current: i === arr.length - 1,
  })),
)

function goToday(): void {
  void router.push({ path: '/workbench', query: { view: 'today' } })
}

onMounted(() => {
  void loadAll()
})
</script>

<template>
  <div class="cockpit">
    <!-- 问候条：问候语 + 日期 chip + CTA -->
    <header class="hero m-in">
      <div class="hero-text">
        <h1 class="hero-title">
          <span class="m-gradient-text">{{ greeting }}，{{ displayName }}</span>
        </h1>
        <p class="hero-sub">
          今日 <b class="hl">{{ todayCount }} 节课</b> · 待办 <b class="hl">{{ todoCount }} 项</b> · {{ month }} 月度驾驶舱
        </p>
      </div>
      <div class="hero-side">
        <div class="date-chip"><i class="chip-dot"></i>{{ todayLabel }}</div>
        <button type="button" class="hero-cta m-shine" @click="goToday">进入今日课程</button>
      </div>
    </header>

    <!-- KPI 行 -->
    <section class="kpis m-stagger" aria-label="本月经营指标">
      <div class="kpi-card m-in m-shine kpi k1">
        <span class="kpi-label"><i></i>本月排课</span>
        <span class="kpi-value num">{{ kpiScheduled }}<small>节</small></span>
        <span v-if="lessonsDelta" class="kpi-delta" :class="lessonsDelta.up ? 'up' : 'down'">
          环比 {{ lessonsDelta.up ? '↑' : '↓' }} {{ Math.abs(lessonsDelta.pct) }}%
        </span>
        <span v-else class="kpi-foot">含顺延与补课</span>
      </div>
      <div class="kpi-card m-in m-shine kpi k2">
        <span class="kpi-label"><i></i>已完成</span>
        <span class="kpi-value num">{{ kpiCompleted }}<small>节</small></span>
        <span class="kpi-foot">含部分上课</span>
      </div>
      <div class="kpi-card m-in m-shine kpi k3">
        <span class="kpi-label"><i></i>本月实际收入</span>
        <span class="kpi-value num kpi-income">{{ kpiIncome }}</span>
        <span v-if="incomeDelta" class="kpi-delta" :class="incomeDelta.up ? 'up' : 'down'">
          环比 {{ incomeDelta.up ? '↑' : '↓' }} {{ Math.abs(incomeDelta.pct) }}%
        </span>
        <span v-else class="kpi-foot">已确认入账</span>
      </div>
      <div class="kpi-card m-in m-shine kpi k4">
        <span class="kpi-label"><i></i>在读学生</span>
        <span class="kpi-value num">{{ kpiStudents }}<small>人</small></span>
        <span class="kpi-foot">当前在读</span>
      </div>
    </section>
    <div v-if="statsError" class="blk-err">
      {{ statsError }}
      <button type="button" class="blk-retry" @click="retryFailed">重试</button>
    </div>

    <!-- 主区：左大卡（今日课表 + 内嵌分布/趋势） / 右待办，等高对齐 -->
    <section class="grid">
      <section class="panel glass main-card">
        <div class="panel-head br">
          <span class="panel-title">今日课表</span>
          <span class="panel-sub push">{{ todayCount }} 节</span>
        </div>
        <div class="panel-body">
          <div v-if="overviewError" class="blk-err">
            {{ overviewError }}
            <button type="button" class="blk-retry" @click="retryFailed">重试</button>
          </div>
          <TodayTimeline
            v-else
            :lessons="overview?.todayLessons ?? []"
            :date="overview?.date || todayStr()"
            :loading="overviewLoading"
            @open-today="goToday"
          />
        </div>
        <!-- 大卡内嵌图表行：分布 + 趋势（对齐设计稿布局，避免主区左右失衡） -->
        <div class="chart-row">
          <div class="inner-card">
            <div class="inner-head">课次状态<span class="inner-sub">{{ month }}</span></div>
            <div v-if="summaryError" class="blk-err">
              {{ summaryError }}
              <button type="button" class="blk-retry" @click="retryFailed">重试</button>
            </div>
            <StatusDonut v-else :segments="donutSegments" :total="donutTotal" :loading="summaryLoading" />
          </div>
          <div class="inner-card">
            <div class="inner-head">近 6 个月课量趋势<span class="inner-sub">已完成节数</span></div>
            <div v-if="trendError" class="blk-err">
              {{ trendError }}
              <button type="button" class="blk-retry" @click="retryFailed">重试</button>
            </div>
            <WeekBars v-else :data="barData" :loading="trendLoading" />
          </div>
        </div>
      </section>
      <aside class="panel glass">
        <div class="panel-head br">
          <span class="panel-title">需要处理</span>
          <span class="panel-sub push">{{ todoCount }} 项</span>
        </div>
        <div class="panel-body">
          <TodoStack
            :todos="overview?.todos ?? []"
            :stats="overview?.stats ?? null"
            :loading="overviewLoading"
          />
        </div>
      </aside>
    </section>
  </div>
</template>

<style scoped>
.cockpit {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding-bottom: 8px;
}
/* ---------- 问候条 ---------- */
.hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.hero-title {
  margin: 0;
  font-size: 24px;
  font-weight: 700;
  line-height: 1.3;
}
.hero-sub {
  margin: 5px 0 0;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.hero-sub .hl {
  color: var(--el-color-warning);
  font-weight: 600;
  font-style: normal;
}
.hero-side {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
}
/* 日期 chip：呼吸绿点 + 玻璃描边（对齐设计稿 date-chip） */
.date-chip {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 16px;
  border: 1px solid var(--css-glass-border);
  border-radius: 20px;
  background: var(--css-glass-bg);
  color: var(--el-text-color-secondary);
  font-size: 12.5px;
}
.chip-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--el-color-success);
  box-shadow: 0 0 8px var(--el-color-success);
  animation: m-dot 2s ease-in-out infinite;
}
.hero-cta {
  flex-shrink: 0;
  border: none;
  background: linear-gradient(135deg, var(--el-color-primary), #6366f1);
  color: #fff;
  font: inherit;
  font-size: 13.5px;
  font-weight: 600;
  padding: 9px 18px;
  border-radius: 999px;
  cursor: pointer;
  box-shadow: 0 2px 12px rgba(59, 130, 246, 0.35);
  transition: box-shadow 0.2s ease, transform 0.15s ease;
}
.hero-cta:hover {
  transform: translateY(-1px);
  box-shadow: 0 4px 18px rgba(59, 130, 246, 0.5);
}
/* ---------- KPI：四色 accent + 顶部渐变光线 + 发光色块 ---------- */
.kpis {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 14px;
}
.kpi {
  position: relative;
  padding: 16px 18px 13px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  overflow: hidden;
}
/* 顶部 accent 光线 */
.kpi::before {
  content: '';
  position: absolute;
  inset: 0 0 auto 0;
  height: 2px;
  background: linear-gradient(90deg, transparent, var(--kc), transparent);
  opacity: 0.9;
  pointer-events: none;
}
.k1 { --kc: #3f6df6; }
.k2 { --kc: #00b578; }
.k3 { --kc: #fbbf24; }
.k4 { --kc: #8b5cf6; }
.kpi-label {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  letter-spacing: 0.03em;
}
.kpi-label i {
  width: 8px;
  height: 8px;
  border-radius: 2px;
  background: var(--kc);
  box-shadow: 0 0 10px var(--kc);
}
.kpi-value {
  font-size: 30px;
  font-weight: 700;
  color: var(--el-text-color-primary);
  line-height: 1.2;
  letter-spacing: 0.02em;
  font-variant-numeric: tabular-nums;
}
.kpi-value small {
  font-size: 13px;
  font-weight: 500;
  color: var(--el-text-color-secondary);
  margin-left: 3px;
}
.kpi-income {
  background: linear-gradient(90deg, var(--el-text-color-primary), var(--kc));
  -webkit-background-clip: text;
  background-clip: text;
  -webkit-text-fill-color: transparent;
}
.kpi-delta {
  font-size: 12px;
  font-weight: 600;
}
.kpi-delta.up {
  color: var(--el-color-success);
}
.kpi-delta.down {
  color: var(--el-color-danger);
}
.kpi-foot {
  font-size: 11.5px;
  color: var(--el-text-color-placeholder);
}
/* ---------- 面板 ---------- */
.glass {
  background: var(--css-glass-bg);
  border: 1px solid var(--css-glass-border);
  box-shadow: var(--css-glass-shadow);
}
/* 面板标题：渐变竖条 + 发光（对齐设计稿 card-head h3::before） */
.panel-title {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}
.panel-title::before {
  content: '';
  width: 3px;
  height: 14px;
  border-radius: 2px;
  background: linear-gradient(180deg, var(--el-color-primary), var(--css-neon-cyan));
  box-shadow: 0 0 8px rgba(34, 211, 238, 0.55);
}
.panel-head {
  min-height: 44px;
}
.panel-body {
  padding: 12px 16px 14px;
}
/* ---------- 主区：左大卡 / 右待办等高 ---------- */
.grid {
  display: grid;
  grid-template-columns: minmax(0, 1.55fr) minmax(300px, 1fr);
  gap: 14px;
  align-items: stretch;
  flex: 1;
  min-height: 460px;
}
/* 大卡内嵌图表行：吸底，随面板高度撑满 */
.main-card {
  display: flex;
  flex-direction: column;
}
.main-card .panel-body {
  flex: 1;
}
.chart-row {
  display: grid;
  grid-template-columns: minmax(220px, 1fr) minmax(0, 1.55fr);
  gap: 12px;
  padding: 0 16px 14px;
  margin-top: auto;
}
.inner-card {
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-light);
}
.inner-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.inner-sub {
  font-size: 11.5px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
}
/* ---------- 深色主题增强（对齐设计稿） ---------- */
html.dark .cockpit .glass,
html.dark .cockpit .kpi-card {
  border-radius: 14px;
}
html.dark .inner-card {
  background: rgba(255, 255, 255, 0.02);
  border-color: rgba(255, 255, 255, 0.08);
}
html.dark .hero-cta {
  background: linear-gradient(135deg, #3b82f6, #6366f1);
  box-shadow: 0 2px 12px rgba(59, 130, 246, 0.4);
}
/* ---------- 错误态 ---------- */
.blk-err {
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--el-color-danger);
  font-size: 13px;
  padding: 14px 2px;
}
.blk-retry {
  border: 1px solid var(--el-color-danger-light-5);
  background: transparent;
  color: var(--el-color-danger);
  font: inherit;
  font-size: 12.5px;
  padding: 3px 12px;
  border-radius: 999px;
  cursor: pointer;
}
.blk-retry:hover {
  background: var(--el-color-danger-light-9);
}
@media (max-width: 1100px) {
  .kpis {
    grid-template-columns: repeat(2, 1fr);
  }
  .grid {
    grid-template-columns: 1fr;
  }
  .chart-row {
    grid-template-columns: 1fr;
  }
}
@media (prefers-reduced-motion: reduce) {
  .chip-dot,
  .m-shine::after {
    animation: none !important;
  }
}
</style>
