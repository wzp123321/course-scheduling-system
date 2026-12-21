<script setup lang="ts">
import type { SlotVO } from '@/types/slot'
import { conflictTooltip } from './useScheduleBoard'
import type { BoardCellView, BoardChip, BoardDayView } from './useScheduleBoard'

/** 月历网格（frontend-design §4.6.6）：行=整月每天，列=时段模板 */
defineProps<{
  days: BoardDayView[]
  slots: SlotVO[]
  dragging: boolean
  dragOverKey: string
  editable: boolean
  currentSubjectId: number
}>()

const emit = defineEmits<{
  (e: 'cell-drag-over', date: string, slotId: number, ev: DragEvent): void
  (e: 'cell-drag-leave', date: string, slotId: number): void
  (e: 'cell-drop', date: string, slotId: number): void
  (e: 'chip-drag-start', ev: DragEvent, chip: BoardChip, day: BoardDayView, cell: BoardCellView): void
  (e: 'chip-drag-end'): void
  (e: 'chip-remove', chip: BoardChip): void
}>()

function chipClass(chip: BoardChip): string[] {
  const classes: string[] = []
  if (chip.kind === 'server' && chip.status === 'COMPLETED') classes.push('done')
  if (chip.status === 'PARTIAL') classes.push('part')
  if (chip.isMakeup || chip.kind === 'makeup') classes.push('mk')
  if (chip.kind === 'added' || chip.kind === 'moved') classes.push('draft')
  if (chip.conflict) classes.push('conflict')
  if (chip.movable) classes.push('draggable')
  return classes
}

function tip(chip: BoardChip): string {
  if (chip.conflict) return conflictTooltip(chip.conflict)
  return chip.reason ?? ''
}
</script>

<template>
  <table class="tgrid">
    <thead>
      <tr>
        <th class="col-date">日期</th>
        <th v-for="slot in slots" :key="slot.id">
          {{ slot.name }}
          <span class="th-time">{{ slot.startTime }}-{{ slot.endTime }}</span>
        </th>
      </tr>
    </thead>
    <tbody>
      <tr v-for="day in days" :key="day.date">
        <td class="col-date" :class="{ ro: !day.editable }">
          <div class="dnum">{{ day.day }}</div>
          <div class="dwd" :class="{ we: day.weekend }">{{ day.weekdayLabel }}</div>
        </td>
        <td
          v-for="cell in day.cells"
          :key="cell.slotId"
          class="cell"
          :class="{
            ro: !cell.editable,
            over: dragging && cell.editable && dragOverKey === cell.key,
          }"
          @dragover.prevent="emit('cell-drag-over', day.date, cell.slotId, $event)"
          @dragleave="emit('cell-drag-leave', day.date, cell.slotId)"
          @drop.prevent.stop="emit('cell-drop', day.date, cell.slotId)"
        >
          <el-tooltip
            v-for="chip in cell.chips"
            :key="chip.key"
            :disabled="!tip(chip)"
            :content="tip(chip)"
            placement="top"
            popper-class="sched-conflict-tip"
          >
            <div
              class="chip"
              :class="chipClass(chip)"
              :draggable="chip.movable ? 'true' : 'false'"
              @dragstart="emit('chip-drag-start', $event, chip, day, cell)"
              @dragend="emit('chip-drag-end')"
            >
              <span class="cname">{{ chip.studentName }}</span>
              <span v-if="chip.isMakeup" class="mktag">顺延</span>
              <span v-if="chip.subjectId !== currentSubjectId" class="sub">{{ chip.subjectName }}</span>
              <button
                v-if="chip.movable || chip.conflict"
                class="cx"
                type="button"
                title="取消排入"
                @click.stop="emit('chip-remove', chip)"
              >
                ×
              </button>
            </div>
          </el-tooltip>
        </td>
      </tr>
    </tbody>
  </table>
</template>

<style scoped>
.chip.draft {
  border-style: dashed;
  border-color: #2b62e6;
  background: #f5f8ff;
  color: #2251c7;
}
.chip.conflict {
  border-color: #d03050;
  background: #fff1f0;
  color: #d03050;
}
.chip .sub {
  font-size: 11px;
  color: #86909c;
  flex-shrink: 0;
}
</style>

<style>
.sched-conflict-tip {
  white-space: pre-line;
  max-width: 320px;
}
</style>
