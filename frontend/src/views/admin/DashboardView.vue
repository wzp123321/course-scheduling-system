<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { getDashboardStats } from '@/api/dashboard'
import MonthSwitcher from '@/components/MonthSwitcher.vue'
import StatCard from '@/components/StatCard.vue'
import type { DashboardStatsVO } from '@/types/dashboard'
import { currentMonth, monthLabel } from '@/utils/date'
import { formatYuan } from '@/utils/money'

/**
 * 统计看板（frontend-design §4.2 / 任务 7.2）：月份切换 + 四张指标卡。
 * 仅渲染契约 §13.1 提供的四项指标；空月份返回全 0 时如实展示 0 / ¥0。
 */
const month = ref(currentMonth())
const stats = ref<DashboardStatsVO | null>(null)
const loading = ref(false)
let seq = 0

const scheduledCount = computed<string | number>(() => stats.value?.scheduledLessonCount ?? '—')
const completedCount = computed<string | number>(() => stats.value?.completedLessonCount ?? '—')
const income = computed(() => (stats.value ? formatYuan(stats.value.actualIncome) : '—'))
const activeCount = computed<string | number>(() => stats.value?.activeStudentCount ?? '—')
const hint = computed(() => `统计月份：${monthLabel(month.value)} · 实收按已收收费单的收款日期统计`)

async function fetchStats(): Promise<void> {
  const mine = ++seq
  loading.value = true
  try {
    const res = await getDashboardStats(month.value)
    // 快速切换月份时丢弃过期响应
    if (mine === seq) stats.value = res
  } catch {
    // 错误提示由请求层统一弹出；保留空态（未加载时显示 —）
    if (mine === seq) stats.value = null
  } finally {
    if (mine === seq) loading.value = false
  }
}

watch(
  month,
  () => {
    void fetchStats()
  },
  { immediate: true },
)
</script>

<template>
  <div class="dashboard-page">
    <div class="sched-bar">
      <MonthSwitcher v-model="month" />
      <span class="muted">{{ hint }}</span>
    </div>
    <div class="stats" v-loading="loading">
      <StatCard
        label="本月排课节数"
        :value="scheduledCount"
        unit="节"
        foot="待上 / 已完成 / 部分上课 / 顺延待排"
      />
      <StatCard
        label="本月已完成节数"
        :value="completedCount"
        unit="节"
        foot="已完成 + 部分上课（部分计 1 节）"
      />
      <StatCard label="本月实际收入" :value="income" foot="已收收费单合计（收款日期在本月）" accent="success" />
      <StatCard label="在读学生数" :value="activeCount" unit="人" foot="当前在读学生（与月份无关）" />
    </div>
  </div>
</template>

<style scoped>
.sched-bar .muted {
  font-size: 12px;
}
.stats {
  min-height: 96px;
}
</style>
