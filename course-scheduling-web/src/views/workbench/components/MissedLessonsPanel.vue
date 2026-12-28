<script setup lang="ts">
import { computed } from 'vue'
import type { WorkbenchLessonVO, WorkbenchMissedLessonsVO } from '@/types/workbench'
import { shortDate } from '@/utils/date'
import { formatSlotRange } from '@/utils/time'

/** 上月漏点：服务端对上月 PENDING 放行补点，补点后不再出现在列表。 */
const props = defineProps<{
  data: WorkbenchMissedLessonsVO | null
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
      empty-text="上月没有漏点课次"
      :border="false"
    >
      <el-table-column label="日期 / 时段" min-width="132">
        <template #default="{ row }">
          <div class="ml-date">
            <strong>{{ shortDate(row.lessonDate) }}</strong>
            <span>{{ timeRange(row) }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="学生" min-width="112">
        <template #default="{ row }">
          <div class="ml-student">
            <strong>{{ row.studentName }}</strong>
            <span v-if="row.isMakeup" class="ml-makeup">顺延</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="学科" min-width="64" prop="subjectName" />
      <el-table-column label="状态" min-width="98">
        <template #default="{ row }">
          <span class="ml-status"><i />{{ row.statusLabel }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" min-width="162" align="right">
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
.ml-date {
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
.ml-date span {
  color: var(--wbv-text-3, #9a9b96);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  line-height: 1.35;
}
.ml-student {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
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
.ml-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--wbv-text-2, #656c75);
  font-size: 12px;
  white-space: nowrap;
}
.ml-status i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #b39a7e;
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
