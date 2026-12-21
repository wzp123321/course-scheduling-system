<script setup lang="ts">
import { computed } from 'vue'
import { shortDate } from '@/utils/date'
import type { DeferredCardVO, DeferredPlacement } from '@/types/schedule'

/** 保存前顺延清单确认（契约 §8.2 / D6）：只列清单与数量，无表单输入 */
const props = defineProps<{
  modelValue: boolean
  cards: DeferredCardVO[]
  placements: Record<number, DeferredPlacement>
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'confirm'): void
}>()

const placedCount = computed(() => props.cards.filter((c) => !!props.placements[c.originLessonId]).length)
const leftCount = computed(() => props.cards.length - placedCount.value)

function close(): void {
  emit('update:modelValue', false)
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="保存排课 · 顺延待补确认"
    width="520px"
    :close-on-click-modal="false"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="task-tip" style="margin-bottom: 12px">
      本次补 <b>{{ placedCount }}</b> 节，还剩 <b>{{ leftCount }}</b> 节未排入。
      未排入的继续挂在顺延待补，下次保存时仍会提示。
    </div>
    <div style="border: 1px solid #f0f1f3; border-radius: 4px; overflow: hidden">
      <div
        v-for="(card, index) in cards"
        :key="card.originLessonId"
        style="display: flex; align-items: center; gap: 8px; padding: 9px 12px; border-bottom: 1px solid #f0f1f3"
        :style="index === cards.length - 1 ? 'border-bottom: none' : ''"
      >
        <el-tag v-if="placements[card.originLessonId]" type="warning" size="small" effect="light" style="flex-shrink: 0">
          顺延
        </el-tag>
        <el-tag v-else type="info" size="small" effect="light" style="flex-shrink: 0">未排入</el-tag>
        <b>{{ card.studentName }}</b>
        <span v-if="placements[card.originLessonId]" class="muted" style="font-size: 12px">
          原 {{ card.sourceMonth }} → {{ shortDate(placements[card.originLessonId].date) }}
          {{ placements[card.originLessonId].slotName }}
          {{ placements[card.originLessonId].slotStart }}-{{ placements[card.originLessonId].slotEnd }}
        </span>
        <span v-else class="muted" style="font-size: 12px">原 {{ card.sourceMonth }} · 继续挂账，可留到下月</span>
      </div>
    </div>
    <template #footer>
      <el-button @click="close">取消</el-button>
      <el-button type="primary" :loading="loading" @click="emit('confirm')">确认并保存</el-button>
    </template>
  </el-dialog>
</template>
