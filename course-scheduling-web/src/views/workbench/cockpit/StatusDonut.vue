<script setup lang="ts">
import { computed } from 'vue'
/**
 * 驾驶舱 · 课次状态环形图（SVG 三段弧 + 描边入场动画）。
 * 数据为 month-summary 口径派生的三态计数；无数据时展示可读空态，不伪造图形。
 */
interface DonutSegment {
  label: string
  value: number
  color: string
}

const props = defineProps<{
  segments: DonutSegment[]
  /** 中心总数值 */
  total: number
  loading?: boolean
}>()

const SIZE = 148
const R = 62
const CIRC = 2 * Math.PI * R
// 弧段间隙，避免分段贴合处糊在一起
const GAP = 4

/** 逐段累加 offset：每段从上一段结束处起笔（segments 异步到达，用 computed 保持响应） */
const arcs = computed(() => {
  const sum = props.segments.reduce((acc, s) => acc + s.value, 0)
  let offset = 0
  return props.segments.map((s, i) => {
    const frac = sum > 0 ? s.value / sum : 0
    const len = Math.max(frac * CIRC - GAP, 0)
    const arc = {
      ...s,
      len,
      off: CIRC - offset,
      delay: 0.15 + i * 0.18,
    }
    offset += frac * CIRC
    return arc
  })
})

const centerLabel = computed(() => `${props.total}`)
</script>

<template>
  <div class="donut-wrap m-in">
    <div v-if="loading" class="donut-skeleton">加载中…</div>
    <div v-else-if="total <= 0" class="donut-empty">本月暂无课次</div>
    <template v-else>
      <div class="donut-box">
        <svg :width="SIZE" :height="SIZE" :viewBox="`0 0 ${SIZE} ${SIZE}`" role="img" aria-label="课次状态分布">
          <g :transform="`rotate(-90 ${SIZE / 2} ${SIZE / 2})`">
            <circle
              :cx="SIZE / 2"
              :cy="SIZE / 2"
              :r="R"
              fill="none"
              stroke="var(--el-fill-color)"
              stroke-width="12"
            />
            <circle
              v-for="arc in arcs"
              :key="arc.label"
              class="donut-arc"
              :cx="SIZE / 2"
              :cy="SIZE / 2"
              :r="R"
              fill="none"
              :stroke="arc.color"
              stroke-width="12"
              stroke-linecap="round"
              :stroke-dasharray="`${arc.len} ${CIRC - arc.len}`"
              :stroke-dashoffset="arc.off"
              :style="{ '--donut-len': `${CIRC}`, '--donut-off': `${arc.off}`, '--m-delay': `${arc.delay}s` }"
            />
          </g>
          <text :x="SIZE / 2" :y="SIZE / 2 - 2" text-anchor="middle" class="donut-total">{{ centerLabel }}</text>
          <text :x="SIZE / 2" :y="SIZE / 2 + 16" text-anchor="middle" class="donut-cap">本月课次</text>
        </svg>
      </div>
      <ul class="donut-legend m-stagger">
        <li v-for="arc in arcs" :key="arc.label">
          <span class="legend-dot" :style="{ background: arc.color }"></span>
          <span class="legend-label">{{ arc.label }}</span>
          <span class="legend-val num">{{ arc.value }}</span>
        </li>
      </ul>
    </template>
  </div>
</template>

<style scoped>
.donut-wrap {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}
.donut-empty,
.donut-skeleton {
  height: 148px;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.donut-total {
  fill: var(--el-text-color-primary);
  font-size: 30px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}
.donut-cap {
  fill: var(--el-text-color-secondary);
  font-size: var(--el-font-size-extra-small);
}
.donut-legend {
  list-style: none;
  margin: 0;
  padding: 0;
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.donut-legend li {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  color: var(--el-text-color-regular);
}
.legend-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex-shrink: 0;
}
.legend-label {
  flex: 1;
  min-width: 0;
}
.legend-val {
  color: var(--el-text-color-primary);
  font-weight: 600;
}
/* 深色主题：弧段霓虹发光 */
html.dark .donut-arc {
  filter: drop-shadow(0 0 5px rgba(140, 190, 255, 0.35));
}
</style>
