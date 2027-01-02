<script setup lang="ts">
import { computed } from 'vue'
import { shortDate } from '@/utils/date'
import { conflictTooltip } from './useScheduleBoard'
import type { DeferredCardVO, DeferredPlacement, ScheduleConflictVO } from '@/types/schedule'

/** 左侧顺延待补面板（frontend-design §4.6.5）：仅同学科卡片可拖拽，整块为取消区 */
const props = defineProps<{
  cards: DeferredCardVO[]
  currentSubjectId: number
  placements: Record<number, DeferredPlacement>
  dragging: boolean
  pickedKey?: string
}>()

const emit = defineEmits<{
  (e: 'deferred-drag-start', ev: DragEvent, card: DeferredCardVO): void
  (e: 'deferred-pick', card: DeferredCardVO): void
  (e: 'drag-end'): void
  (e: 'cancel-drop'): void
  (e: 'cancel-placement', originLessonId: number): void
}>()

const unplacedCount = computed(() => props.cards.filter((c) => !props.placements[c.originLessonId]).length)

const placement = (card: DeferredCardVO): DeferredPlacement | undefined => {
  return props.placements[card.originLessonId]
};

const conflictText = (conflict: ScheduleConflictVO | undefined): string => {
  return conflict ? conflictTooltip(conflict) : ''
};

const onDragStart = (e: DragEvent, card: DeferredCardVO): void => {
  if (card.subjectId !== props.currentSubjectId) {
    e.preventDefault()
    return
  }
  emit('deferred-drag-start', e, card)
};
</script>

<template>
  <div class="side-panel" @dragover.prevent @drop.stop.prevent="emit('cancel-drop')">
    <div class="side-head">
      <span>顺延待补</span>
      <span class="cnt">{{ unplacedCount }} 节待补</span>
    </div>
    <div class="side-body tall">
      <template v-if="cards.length">
        <div
          v-for="card in cards"
          :key="card.originLessonId"
          class="pool-chip mk"
          :class="{ placed: !!placement(card), picked: pickedKey === `deferred:${card.originLessonId}` }"
          :draggable="card.subjectId === currentSubjectId ? 'true' : 'false'"
          :title="card.subjectId === currentSubjectId ? '点击选中后点击格子补入，也可直接拖拽' : `其他学科，请在「${card.subjectName}」排课中补课`"
          @dragstart="onDragStart($event, card)"
          @dragend="emit('drag-end')"
          @click="emit('deferred-pick', card)"
        >
          <span>
            {{ card.studentName }}
            <span class="sub" style="margin-left: 4px">原 {{ card.sourceMonth }}</span>
          </span>
          <el-tooltip
            v-if="card.subjectId !== currentSubjectId"
            :content="`其他学科，请在「${card.subjectName}」排课中补课`"
            placement="top"
          >
            <span class="sub">其他学科</span>
          </el-tooltip>
          <el-tooltip v-else-if="placement(card)?.conflict" :content="conflictText(placement(card)?.conflict)" placement="top">
            <span class="sub danger-text">
              已排入 {{ shortDate(placement(card)!.date) }} {{ placement(card)!.slotName }} · 冲突
            </span>
          </el-tooltip>
          <span v-else-if="placement(card)" class="sub">
            已排入 {{ shortDate(placement(card)!.date) }} {{ placement(card)!.slotName }}
          </span>
          <span v-else class="sub">{{ card.subjectName }} · {{ card.slotName }} · 待补</span>
          <button
            v-if="placement(card)"
            class="cx"
            type="button"
            title="取消排入"
            @click.stop="emit('cancel-placement', card.originLessonId)"
          >
            ×
          </button>
        </div>
      </template>
      <div v-else class="muted" style="font-size: 12px; padding: 4px 2px">暂无顺延待补</div>
    </div>
  </div>
</template>

<style scoped>
.pool-chip .cx {
  display: none;
  border: none;
  background: transparent;
  color: inherit;
  cursor: pointer;
  font-size: 13px;
  line-height: 1;
  padding: 0 2px;
  opacity: 0.7;
  flex-shrink: 0;
}
.pool-chip:hover .cx {
  display: inline-block;
}
.pool-chip.picked {
  outline: 2px solid var(--el-color-primary);
  outline-offset: -2px;
}
</style>
