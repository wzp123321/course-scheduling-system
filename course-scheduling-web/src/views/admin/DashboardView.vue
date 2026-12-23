<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { getDashboardStats } from '@/api/dashboard'
import { listLessons } from '@/api/lesson'
import MonthSwitcher from '@/components/MonthSwitcher.vue'
import StatCard from '@/components/StatCard.vue'
import StatusTag from '@/components/StatusTag.vue'
import type { DashboardStatsVO } from '@/types/dashboard'
import type { LessonListItemVO } from '@/types/lesson'
import { currentMonth, monthLabel } from '@/utils/date'
import { formatYuan } from '@/utils/money'
import { useAgentContextStore } from '@/stores/agentContext'
import { monthQuery } from '@/utils/agent'

/**
 * 统计看板：月份切换 + 四张指标卡 + 本月课次状态分布 / 学生课时排行 / 最近课次。
 * 指标取自 dashboard/stats；明细取自 lessons 列表（同月一次请求，前端聚合），均为真实数据。
 */
const month = ref(currentMonth())
const agentContext = useAgentContextStore()
const CONTEXT_OWNER = 'admin-dashboard'
const stats = ref<DashboardStatsVO | null>(null)
const lessons = ref<LessonListItemVO[]>([])
const loading = ref(false)
let seq = 0

// 助手页面上下文（design-detail §10.6.1）：仅 routeName + 当前看板月份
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
onBeforeUnmount(() => agentContext.clearPageContext(CONTEXT_OWNER))

const scheduledCount = computed<string | number>(() => stats.value?.scheduledLessonCount ?? '—')
const completedCount = computed<string | number>(() => stats.value?.completedLessonCount ?? '—')
const income = computed(() => (stats.value ? formatYuan(stats.value.actualIncome) : '—'))
const activeCount = computed<string | number>(() => stats.value?.activeStudentCount ?? '—')
const hint = computed(() => `统计月份：${monthLabel(month.value)} · 实收按已收收费单的收款日期统计`)

/** 状态分布：按 statusLabel 聚合，活记录优先展示 */
const statusRows = computed(() => {
  const map = new Map<string, number>()
  for (const l of lessons.value) {
    const key = l.statusLabel || l.status
    map.set(key, (map.get(key) ?? 0) + 1)
  }
  const max = Math.max(1, ...map.values())
  return [...map.entries()]
    .map(([label, count]) => ({ label, count, pct: Math.round((count / max) * 100) }))
    .sort((a, b) => b.count - a.count)
})

/** 学生课时排行：按月内课次节数降序，取前 6 */
const studentRows = computed(() => {
  const map = new Map<string, number>()
  for (const l of lessons.value) {
    map.set(l.studentName, (map.get(l.studentName) ?? 0) + 1)
  }
  const max = Math.max(1, ...map.values())
  return [...map.entries()]
    .map(([name, count]) => ({ name, count, pct: Math.round((count / max) * 100) }))
    .sort((a, b) => b.count - a.count)
    .slice(0, 6)
})

/** 最近课次：按月内日期倒序，取前 8 */
const recentLessons = computed(() =>
  [...lessons.value]
    .sort((a, b) => (b.lessonDate || '').localeCompare(a.lessonDate || ''))
    .slice(0, 8),
)

/** 后端每页上限 100，按页拉全量再做前端聚合 */
const LESSON_PAGE_SIZE = 100
const MAX_LESSON_PAGES = 20

async function fetchMonthLessons(targetMonth: string): Promise<LessonListItemVO[]> {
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
}

async function fetchData(): Promise<void> {
  const mine = ++seq
  loading.value = true
  try {
    const [statRes, monthLessons] = await Promise.all([
      getDashboardStats(month.value),
      fetchMonthLessons(month.value),
    ])
    if (mine === seq) {
      stats.value = statRes
      lessons.value = monthLessons
    }
  } catch {
    // 错误提示由请求层统一弹出；保留空态
    if (mine === seq) {
      stats.value = null
      lessons.value = []
    }
  } finally {
    if (mine === seq) loading.value = false
  }
}

watch(month, () => { void fetchData() }, { immediate: true })
</script>

<template>
  <div class="dashboard-page" v-loading="loading">
    <div class="sched-bar">
      <MonthSwitcher v-model="month" />
      <span class="muted">{{ hint }}</span>
    </div>

    <div class="stats">
      <StatCard label="本月排课节数" :value="scheduledCount" unit="节" foot="待上 / 已完成 / 部分上课 / 顺延待排" />
      <StatCard label="本月已完成节数" :value="completedCount" unit="节" foot="已完成 + 部分上课（部分计 1 节）" />
      <StatCard label="本月实际收入" :value="income" foot="已收收费单合计（收款日期在本月）" accent="success" />
      <StatCard label="在读学生数" :value="activeCount" unit="人" foot="当前在读学生（与月份无关）" />
    </div>

    <div class="ana-grid">
      <div class="panel">
        <div class="panel-head br">
          <div class="panel-title-wrap">
            <span class="panel-title">课次状态分布</span>
            <span class="panel-sub">{{ monthLabel(month) }} · 共 {{ lessons.length }} 节</span>
          </div>
        </div>
        <div class="dist-body">
          <div v-for="row in statusRows" :key="row.label" class="bar-row">
            <span class="bar-label">{{ row.label }}</span>
            <span class="bar-track"><span class="bar-fill" :style="{ width: row.pct + '%' }" /></span>
            <span class="bar-num">{{ row.count }}</span>
          </div>
          <div v-if="!statusRows.length" class="empty-line">本月暂无课次</div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head br">
          <div class="panel-title-wrap">
            <span class="panel-title">学生课时排行</span>
            <span class="panel-sub">按本月课次节数</span>
          </div>
        </div>
        <div class="dist-body">
          <div v-for="(row, i) in studentRows" :key="row.name" class="bar-row">
            <span class="bar-label rank">{{ i + 1 }}. {{ row.name }}</span>
            <span class="bar-track"><span class="bar-fill alt" :style="{ width: row.pct + '%' }" /></span>
            <span class="bar-num">{{ row.count }}</span>
          </div>
          <div v-if="!studentRows.length" class="empty-line">本月暂无课次</div>
        </div>
      </div>
    </div>

    <div class="panel">
      <div class="panel-head br">
        <div class="panel-title-wrap">
          <span class="panel-title">最近课次</span>
          <span class="panel-sub">{{ monthLabel(month) }} · 最新 8 节</span>
        </div>
      </div>
      <el-table :data="recentLessons" style="width: 100%">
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
      <div v-if="!recentLessons.length" class="empty-line">本月暂无课次</div>
    </div>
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
.sched-bar .muted {
  font-size: 12px;
}
.dist-body {
  padding: 10px 14px;
}
.bar-label.rank {
  width: 84px;
}
.bar-fill.alt {
  background: #6b91ee;
}
</style>
