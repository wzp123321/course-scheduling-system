<script setup lang="ts">
import { computed } from 'vue'
/**
 * 驾驶舱 · 近 6 个月课量趋势柱图（CSS 生长动画 + 本月脉冲）。
 * 数据为 dashboard-trend 的已完成节数序列；接口失败 / 空序列时展示空态。
 */
interface BarItem {
  label: string
  value: number
  /** 是否为末月（本月） */
  current?: boolean
}

const props = defineProps<{ data: BarItem[]; loading?: boolean }>()

/** 相对最大值的柱高百分比；最大值为 0 时空态（data 异步到达，用 computed 保持响应） */
const max = computed(() => props.data.reduce((acc, b) => Math.max(acc, b.value), 0))

function heightOf(value: number): string {
  if (max.value <= 0) return '0%'
  return `${Math.max((value / max.value) * 100, value > 0 ? 8 : 2)}%`
}
</script>

<template>
  <div class="bars-wrap m-in">
    <div v-if="loading" class="bars-skeleton">加载中…</div>
    <div v-else-if="!data.length || max <= 0" class="bars-empty">暂无趋势数据</div>
    <div v-else class="bars" role="img" aria-label="近 6 个月课量趋势">
      <div v-for="(b, i) in data" :key="b.label" class="s-col" :title="`${b.label} 已完成 ${b.value} 节`">
        <span class="s-val num">{{ b.value }}</span>
        <div class="s-track">
          <div
            class="s-bar bar-grow"
            :class="{ 'bar-pulse s-current': b.current }"
            :style="{ height: heightOf(b.value), '--m-delay': `${i * 0.07}s` }"
          ></div>
        </div>
        <span class="s-label" :class="{ 's-current-label': b.current }">{{ b.label }}</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.bars-wrap {
  height: 168px;
  display: flex;
}
.bars-empty,
.bars-skeleton {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.bars {
  flex: 1;
  display: flex;
  align-items: stretch;
  gap: 10px;
}
.s-col {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: flex-end;
  gap: 5px;
  height: 100%;
  min-width: 0;
}
.s-val {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
  font-variant-numeric: tabular-nums;
}
.s-track {
  width: 100%;
  max-width: 30px;
  flex: 1;
  display: flex;
  align-items: flex-end;
  justify-content: center;
}
.s-bar {
  width: 100%;
  border-radius: 5px 5px 2px 2px;
  background: linear-gradient(180deg, var(--el-color-primary), var(--el-color-primary-light-5));
  box-shadow: 0 0 10px rgba(34, 211, 238, 0.18);
}
.s-bar.s-current {
  background: linear-gradient(180deg, var(--css-neon-cyan), var(--el-color-primary));
}
.s-label {
  font-size: var(--el-font-size-extra-small);
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}
.s-current-label {
  color: var(--css-neon-cyan);
  font-weight: 600;
}
</style>
