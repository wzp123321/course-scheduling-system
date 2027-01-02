<script setup lang="ts">
import { computed } from 'vue'
import { ArrowLeft, ArrowRight } from '@element-plus/icons-vue'
import { addMonths, monthLabel } from '@/utils/date'

/**
 * 月份 ‹ › 切换（frontend-design §3.6.5）：配合 .sched-bar 使用的内联控件。
 * v-model 为 'YYYY-MM'；min / max 为可选边界（含边界），到达边界时对应按钮禁用且不再 emit。
 */
const props = defineProps<{
  /** 'YYYY-MM' */
  modelValue: string
  /** 最早可选月份 'YYYY-MM'（含） */
  min?: string
  /** 最晚可选月份 'YYYY-MM'（含） */
  max?: string
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
}>()

const prevDisabled = computed(() => {
  if (!props.min) return false
  return addMonths(props.modelValue, -1) < props.min
})

const nextDisabled = computed(() => {
  if (!props.max) return false
  return addMonths(props.modelValue, 1) > props.max
})

const shift = (delta: number): void => {
  const next = addMonths(props.modelValue, delta)
  if (next === props.modelValue) return
  if (props.min && next < props.min) return
  if (props.max && next > props.max) return
  emit('update:modelValue', next)
};
</script>

<template>
  <span class="month-switcher">
    <el-button-group>
      <el-button :icon="ArrowLeft" :disabled="prevDisabled" title="上个月" aria-label="上个月" @click="shift(-1)" />
      <el-button :icon="ArrowRight" :disabled="nextDisabled" title="下个月" aria-label="下个月" @click="shift(1)" />
    </el-button-group>
    <span class="sched-month">{{ monthLabel(modelValue) }}</span>
  </span>
</template>

<style scoped>
.month-switcher {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}
</style>
