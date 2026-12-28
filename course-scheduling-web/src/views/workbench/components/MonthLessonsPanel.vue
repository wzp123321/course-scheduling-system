<script setup lang="ts">
import { computed } from 'vue'
import type { WorkbenchLessonVO, WorkbenchMonthLessonsVO } from '@/types/workbench'
import { shortDate } from '@/utils/date'
import { formatSlotRange } from '@/utils/time'

/** 月度课程明细：已上/待记录都在这里按课次办理，服务端返回的分页与排序不被前端改写。 */
const props = defineProps<{
  data: WorkbenchMonthLessonsVO | null
  loading: boolean
  guidedLessonId?: number | null
}>()

const emit = defineEmits<{
  (e: 'complete', lesson: WorkbenchLessonVO): void
  (e: 'partial', lesson: WorkbenchLessonVO): void
  (e: 'leave', lesson: WorkbenchLessonVO): void
}>()

const lessons = computed(() => props.data?.lessons ?? [])

function rowClassName({ row }: { row: WorkbenchLessonVO }): string {
  return [
    row.operable ? 'is-actionable' : '',
    props.guidedLessonId === row.lessonId ? 'agent-guided-lesson' : '',
  ]
    .filter(Boolean)
    .join(' ')
}

function statusTone(status: string): string {
  if (status === 'COMPLETED') return 'success'
  if (status === 'PARTIAL') return 'warning'
  if (status === 'PENDING' || status === 'DEFERRED_PENDING') return 'neutral'
  return 'muted'
}

function timeRange(lesson: WorkbenchLessonVO): string {
  return formatSlotRange(lesson.slotStart, lesson.slotEnd).replace(' - ', '–')
}
</script>

<template>
  <div class="ml-wrap">
    <el-table
      v-loading="loading"
      :data="lessons"
      row-key="lessonId"
      :row-class-name="rowClassName"
      class="ml-table"
      empty-text="这个月还没有课程记录"
      :border="false"
    >
      <el-table-column label="日期 / 时段" min-width="138">
        <template #default="{ row }">
          <div class="ml-date">
            <strong>{{ shortDate(row.lessonDate) }}</strong>
            <span>{{ timeRange(row) }}</span>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="学生" min-width="128">
        <template #default="{ row }">
          <div class="ml-student">
            <span class="ml-avatar">{{ row.studentName.slice(0, 1) }}</span>
            <strong>{{ row.studentName }}</strong>
            <span v-if="row.isMakeup" class="ml-makeup">顺延</span>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="学科" min-width="70">
        <template #default="{ row }"><span class="ml-subject">{{ row.subjectName }}</span></template>
      </el-table-column>

      <el-table-column label="状态" min-width="150">
        <template #default="{ row }">
          <div class="ml-status-cell">
            <span :class="['ml-status', `tone-${statusTone(row.status)}`]">
              <i /><span>{{ row.statusLabel }}</span>
            </span>
            <span v-if="row.status === 'PARTIAL' && row.actualMinutes !== null" class="ml-subline">
              实上 {{ row.actualMinutes }} 分钟 · 少上 {{ row.shortMinutes }} 分钟
            </span>
            <span v-else-if="row.operable" class="ml-subline ml-need">待记录</span>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="操作" min-width="170" align="right">
        <template #default="{ row }">
          <div v-if="row.operable" class="ml-actions">
            <el-button link type="primary" class="ml-action primary" @click="emit('complete', row)">完成</el-button>
            <el-button link class="ml-action" @click="emit('partial', row)">部分上课</el-button>
            <el-button link class="ml-action quiet" @click="emit('leave', row)">请假</el-button>
          </div>
          <span v-else class="ml-note">{{ row.status === 'PENDING' ? '未到操作范围' : '—' }}</span>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<style scoped>
.ml-wrap {
  min-width: 0;
}
.ml-table {
  --el-table-border-color: var(--wbv-line-soft, #efede8);
  --el-table-header-bg-color: #fbfbf8;
  --el-table-row-hover-bg-color: #fbfbf8;
  --el-table-bg-color: transparent;
  --el-table-tr-bg-color: transparent;
  color: var(--wbv-text, #252a31);
  font-size: 12px;
}
.ml-table :deep(th.el-table__cell) {
  height: 38px;
  padding: 0;
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  font-weight: 500;
}
.ml-table :deep(td.el-table__cell) {
  padding: 12px 0;
}
.ml-table :deep(.cell) {
  padding: 0 12px;
}
.ml-table :deep(.el-table__body tr.is-actionable > td.el-table__cell) {
  background: #f8fafe;
}
.ml-table :deep(.el-table__body tr.agent-guided-lesson > td.el-table__cell) {
  box-shadow: inset 0 2px 0 var(--el-color-primary-light-5), inset 0 -2px 0 var(--el-color-primary-light-5);
}
.ml-date,
.ml-status-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
.ml-date strong {
  color: var(--wbv-text, #252a31);
  font-size: 12px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.ml-date span,
.ml-subline {
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  line-height: 1.35;
}
.ml-student {
  display: flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
}
.ml-avatar {
  display: inline-grid;
  width: 24px;
  height: 24px;
  flex: 0 0 auto;
  place-items: center;
  border-radius: 50%;
  background: #e9ebee;
  color: #68717d;
  font-size: 10px;
  font-weight: 600;
}
.ml-student strong {
  overflow: hidden;
  font-size: 12px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ml-makeup {
  flex: 0 0 auto;
  color: #a55a00;
  font-size: 10px;
}
.ml-subject {
  color: var(--wbv-text-2, #656c75);
}
.ml-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  width: fit-content;
  font-size: 12px;
  white-space: nowrap;
}
.ml-status i {
  width: 5px;
  height: 5px;
  flex: 0 0 auto;
  border-radius: 50%;
  background: currentColor;
}
.tone-success {
  color: #3f7a58;
}
.tone-warning {
  color: #a55a00;
}
.tone-neutral {
  color: var(--wbv-text-2, #656c75);
}
.tone-muted {
  color: var(--wbv-text-3, #9a9b96);
}
.ml-need {
  color: #a55a00;
}
.ml-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 2px;
  white-space: nowrap;
}
.ml-action {
  margin: 0 !important;
  padding: 2px 4px;
  color: #255fbf;
  font-size: 11px;
}
.ml-action.primary {
  font-weight: 600;
}
.ml-action.quiet {
  color: var(--wbv-text-2, #656c75);
}
.ml-note {
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
}
</style>
