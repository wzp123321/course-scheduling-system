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
  pickedKey?: string
}>()

const emit = defineEmits<{
  (e: 'cell-drag-over', date: string, slotId: number, ev: DragEvent): void
  (e: 'cell-drag-leave', date: string, slotId: number): void
  (e: 'cell-drop', date: string, slotId: number): void
  (e: 'chip-drag-start', ev: DragEvent, chip: BoardChip, day: BoardDayView, cell: BoardCellView): void
  (e: 'chip-drag-end'): void
  (e: 'chip-remove', chip: BoardChip): void
  (e: 'chip-pick', chip: BoardChip, day: BoardDayView, cell: BoardCellView): void
  (e: 'cell-click', date: string, slotId: number): void
}>()

const chipClass = (chip: BoardChip): string[] => {
  const classes: string[] = []
  if (chip.kind === 'server' && chip.status === 'COMPLETED') classes.push('done')
  if (chip.status === 'PARTIAL') classes.push('part')
  if (chip.isMakeup || chip.kind === 'makeup') classes.push('mk')
  if (chip.kind === 'added' || chip.kind === 'moved') classes.push('draft')
  if (chip.conflict) classes.push('conflict')
  if (chip.movable) classes.push('draggable')
  return classes
};

const tip = (chip: BoardChip): string => {
  const lines: string[] = []
  if (chip.conflict) lines.push(conflictTooltip(chip.conflict))
  const meta = [chip.subjectName, chip.statusLabel]
  if (chip.isMakeup || chip.kind === 'makeup') meta.push('顺延补课')
  if (chip.pausedPending) meta.push('暂停待排')
  if (chip.kind !== 'server') meta.push('草稿未保存')
  if (chip.billId === null) meta.push('未挂账')
  lines.push(meta.join(' · '))
  if (chip.reason) lines.push(chip.reason)
  return lines.join('\n')
};
</script>

<template>
  <table class="tgrid">
    <thead>
      <tr>
        <th class="col-date">日期</th>
        <th v-for="slot in slots" :key="slot.id">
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
          @click="emit('cell-click', day.date, cell.slotId)"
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
              :class="[...chipClass(chip), { picked: pickedKey === chip.key }]"
              :draggable="chip.movable ? 'true' : 'false'"
              @dragstart="emit('chip-drag-start', $event, chip, day, cell)"
              @dragend="emit('chip-drag-end')"
              @click.stop="emit('chip-pick', chip, day, cell)"
            >
              <span class="cname">{{ chip.studentName }}</span>
              <span v-if="chip.status === 'COMPLETED' || chip.status === 'PARTIAL' || chip.pausedPending" class="stat">
                {{ chip.pausedPending ? '暂停' : chip.statusLabel }}
              </span>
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
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary-dark-2);
}
.chip.conflict {
  border-color: var(--el-color-danger);
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
}
.chip .sub {
  font-size: var(--el-font-size-extra-small);
  color: var(--el-text-color-secondary);
  flex-shrink: 0;
}
.chip .stat {
  flex-shrink: 0;
  font-size: var(--el-font-size-extra-small);
  color: var(--el-text-color-secondary);
}
.chip.picked {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 1px;
}
</style>

<style>
.sched-conflict-tip {
  white-space: pre-line;
  max-width: 320px;
}
</style>
