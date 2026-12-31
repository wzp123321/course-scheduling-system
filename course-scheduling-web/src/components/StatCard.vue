<script setup lang="ts">
import { computed } from 'vue'

/**
 * 指标卡（frontend-design §3.6.5）：沿用 layout.css 的 .stat / .stat-label / .stat-value / .stat-foot。
 */
const props = withDefaults(
  defineProps<{
    label: string
    value: string | number
    unit?: string
    foot?: string
    accent?: 'default' | 'success' | 'warning' | 'danger'
  }>(),
  {
    unit: '',
    foot: '',
    accent: 'default',
  },
)

const valueClass = computed(() => {
  switch (props.accent) {
    case 'success':
      return 'stat-success'
    case 'warning':
      return 'stat-warning'
    case 'danger':
      return 'danger-text'
    default:
      return ''
  }
})
</script>

<template>
  <div class="stat">
    <div class="stat-label">{{ label }}</div>
    <div class="stat-value" :class="valueClass">
      {{ value }}<small v-if="unit">{{ unit }}</small>
    </div>
    <div v-if="foot" class="stat-foot">{{ foot }}</div>
  </div>
</template>

<style scoped>
.stat-success {
  color: var(--el-color-success);
}
.stat-warning {
  color: var(--el-color-warning);
}
</style>
